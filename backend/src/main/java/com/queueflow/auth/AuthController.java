package com.queueflow.auth;

import com.queueflow.user.User;
import com.queueflow.common.ApiException;
import com.queueflow.config.JwtAuthFilter.AuthUser;
import com.queueflow.config.JwtService;
import com.queueflow.config.SessionRevocationService;
import com.queueflow.establishment.EstablishmentRepository;
import com.queueflow.user.UserRepository;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    public static final String SESSION_COOKIE = "qf_session";

    private final UserRepository users;
    private final EstablishmentRepository establishments;
    private final PasswordEncoder encoder;
    private final JwtService jwt;
    private final SessionRevocationService sessionRevocation;
    private final LoginAttemptLimiter loginLimiter;

    @Value("${app.auth.cookie-secure:false}")
    private boolean cookieSecure;

    @Value("${app.auth.cookie-same-site:Lax}")
    private String cookieSameSite;

    public record RegisterReq(
            @NotBlank(message = "Informe o nome") String name,
            @NotBlank @Email(message = "Email inválido") String email,
            @NotBlank @Size(min = 12, max = 72, message = "A senha deve ter entre 12 e 72 caracteres") String password) {}
    public record LoginReq(@NotBlank @Email String email, @NotBlank String password) {}
    public record LoginResp(Long id, String name, String email, String role, boolean mustChangePassword) {
        public static LoginResp of(User u) { return new LoginResp(u.getId(), u.getName(), u.getEmail(), u.getRole().name(), u.isMustChangePassword()); }
    }
    public record ChangePasswordReq(
            @NotBlank(message = "Informe a senha atual") String currentPassword,
            @NotBlank @Size(min = 12, max = 72, message = "A nova senha deve ter entre 12 e 72 caracteres") String newPassword) {}

    /**
     * Cadastro público existe apenas para o bootstrap: o PRIMEIRO usuário do
     * sistema (que vira ADMIN). Com qualquer usuário já cadastrado, o endpoint
     * fecha — antes qualquer visitante criava uma conta de atendente e operava
     * a fila (chamar/finalizar senhas). Novos usuários são criados por um
     * administrador em /api/users, com troca de senha obrigatória no 1º acesso.
     */
    @PostMapping("/register")
    @org.springframework.transaction.annotation.Transactional
    public ResponseEntity<LoginResp> register(@jakarta.validation.Valid @RequestBody RegisterReq req) {
        users.lockUserProvisioning(); // serializa a checagem de primeiro usuário
        if (users.count() > 0)
            throw new ApiException(HttpStatus.FORBIDDEN,
                    "Cadastro público indisponível. Novos usuários são criados por um administrador.");
        User user = User.builder()
                .name(req.name().trim())
                .email(req.email().trim())
                .passwordHash(encoder.encode(req.password()))
                .role(User.Role.ADMIN)
                .active(true)
                .createdAt(Instant.now())
                .build();
        if (establishments.count() == 0) {
            establishments.save(com.queueflow.establishment.Establishment.builder()
                    .name("Estabelecimento Principal").createdAt(Instant.now()).build());
        }
        User saved = users.save(user);
        return authenticated(saved);
    }

    @PostMapping("/login")
    public ResponseEntity<LoginResp> login(@RequestBody LoginReq req) {
        loginLimiter.check(req.email()); // cota por conta, complementar ao limite por IP
        User user = users.findByEmailIgnoreCase(req.email().trim())
                .orElseThrow(() -> new BadCredentialsException("Credenciais inválidas."));
        if (!user.isActive()) throw new ApiException(HttpStatus.FORBIDDEN, "Usuário desativado. Contate um administrador.");
        if (!encoder.matches(req.password(), user.getPasswordHash())) throw new BadCredentialsException("Credenciais inválidas.");
        return authenticated(user);
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @CookieValue(name = SESSION_COOKIE, required = false) String presentedToken) {
        // revoga o token apresentado (lista de revogação): ele deixa de autenticar HTTP e WS
        // imediatamente, sem esperar a expiração natural de 24h
        if (presentedToken != null && !presentedToken.isBlank()) {
            var claims = jwt.parse(presentedToken);
            if (claims != null) {
                sessionRevocation.revokeToken(claims.getId(), claims.getExpiration().toInstant());
            }
        }
        ResponseCookie cookie = ResponseCookie.from(SESSION_COOKIE, "")
                .httpOnly(true)
                .secure(cookieSecure)
                .sameSite(cookieSameSite)
                .path("/")
                .maxAge(Duration.ZERO)
                .build();
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie.toString()).build();
    }

    @PostMapping("/change-password")
    public ResponseEntity<LoginResp> changePassword(@jakarta.validation.Valid @RequestBody ChangePasswordReq req, java.security.Principal principal) {
        AuthUser au = (AuthUser) ((org.springframework.security.core.Authentication) principal).getPrincipal();
        User user = users.findById(au.id())
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Sessão inválida."));
        if (!encoder.matches(req.currentPassword(), user.getPasswordHash())) throw new BadCredentialsException("Senha atual incorreta.");
        if (req.currentPassword().equals(req.newPassword())) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "A nova senha deve ser diferente da senha atual.");
        user.setPasswordHash(encoder.encode(req.newPassword()));
        user.setMustChangePassword(false);
        user.setTokenVersion((user.getTokenVersion() == null ? 0 : user.getTokenVersion()) + 1); // revoga sessões anteriores
        User saved = users.save(user);
        sessionRevocation.bumpTokenVersion(saved.getEmail(), saved.getTokenVersion()); // derruba sessões WS antigas na hora
        return authenticated(saved);
    }

    @GetMapping("/me")
    public Map<String, Object> me(java.security.Principal principal) {
        AuthUser au = (AuthUser) ((org.springframework.security.core.Authentication) principal).getPrincipal();
        return Map.of("id", au.id(), "name", au.name(), "email", au.email(), "role", au.role().name(), "mustChangePassword", au.mustChangePassword());
    }

    private ResponseEntity<LoginResp> authenticated(User user) {
        String token = jwt.generate(user.getEmail(), user.getRole().name(), user.getTokenVersion());
        ResponseCookie cookie = ResponseCookie.from(SESSION_COOKIE, token)
                .httpOnly(true)
                .secure(cookieSecure)
                .sameSite(cookieSameSite)
                .path("/")
                .maxAge(Duration.ofMillis(jwt.expirationMs()))
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie.toString())
                .body(LoginResp.of(user));
    }
}
