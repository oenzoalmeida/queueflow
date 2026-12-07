package com.queueflow.user;

import com.queueflow.common.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    private final UserRepository users;
    private final org.springframework.security.crypto.password.PasswordEncoder encoder;
    private final com.queueflow.config.SessionRevocationService sessionRevocation;

    public record CreateReq(@NotBlank @Size(max = 120) String name,
                            @NotBlank @Email String email,
                            @NotBlank @Size(min = 12, max = 72) String password) {}
    public record UpdateReq(@Size(max = 120) String name,
                            @Email String email,
                            @Size(min = 12, max = 72) String password,
                            Boolean active) {}
    public record UserDTO(Long id, String name, String email, String role, boolean active,
                          boolean mustChangePassword, Instant createdAt) {
        static UserDTO of(User u) { return new UserDTO(u.getId(), u.getName(), u.getEmail(), u.getRole().name(), u.isActive(), u.isMustChangePassword(), u.getCreatedAt()); }
    }

    @GetMapping
    public List<UserDTO> list() { return users.findAllByOrderByNameAsc().stream().map(UserDTO::of).toList(); }

    @PostMapping
    public UserDTO create(@Valid @RequestBody CreateReq req) {
        if (users.existsByEmailIgnoreCase(req.email().trim()))
            throw new ApiException(HttpStatus.CONFLICT, "Email já cadastrado.");
        // senha definida pelo admin é provisória: troca obrigatória no primeiro acesso
        return UserDTO.of(users.save(User.builder()
                .name(req.name().trim()).email(req.email().trim())
                .passwordHash(encoder.encode(req.password()))
                .role(User.Role.ATTENDANT).active(true).mustChangePassword(true).createdAt(Instant.now()).build()));
    }

    public record ResetResp(UserDTO user, String temporaryPassword) {}

    /** Recuperação segura sem e-mail: senha temporária exclusiva, troca obrigatória, sessões antigas revogadas. */
    @PostMapping("/{id}/reset-password")
    public org.springframework.http.ResponseEntity<ResetResp> resetPassword(@PathVariable Long id) {
        User u = users.findById(id).orElseThrow(() -> new ApiException.NotFound("Usuário não encontrado."));
        String temp = TemporaryPassword.generate();
        u.setPasswordHash(encoder.encode(temp));
        u.setMustChangePassword(true);
        u.setTokenVersion((u.getTokenVersion() == null ? 0 : u.getTokenVersion()) + 1);
        User saved = users.save(u);
        sessionRevocation.bumpTokenVersion(saved.getEmail(), saved.getTokenVersion());
        return org.springframework.http.ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .body(new ResetResp(UserDTO.of(saved), temp));
    }

    /** Encerra todas as sessões do usuário sem mudar a senha. */
    @PostMapping("/{id}/revoke-sessions")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revokeSessions(@PathVariable Long id) {
        User u = users.findById(id).orElseThrow(() -> new ApiException.NotFound("Usuário não encontrado."));
        u.setTokenVersion((u.getTokenVersion() == null ? 0 : u.getTokenVersion()) + 1);
        User saved = users.save(u);
        sessionRevocation.bumpTokenVersion(saved.getEmail(), saved.getTokenVersion());
    }

    @PutMapping("/{id}")
    public UserDTO update(@PathVariable Long id, @Valid @RequestBody UpdateReq req) {
        User u = users.findById(id).orElseThrow(() -> new ApiException.NotFound("Usuário não encontrado."));
        if (req.email() != null) {
            var other = users.findByEmailIgnoreCase(req.email().trim());
            if (other.isPresent() && !other.get().getId().equals(id))
                throw new ApiException(HttpStatus.CONFLICT, "Email já cadastrado.");
            u.setEmail(req.email().trim());
        }
        if (req.name() != null && !req.name().isBlank()) u.setName(req.name().trim());
        if (req.password() != null && !req.password().isBlank()) {
            if (req.password().length() < 12) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "Senha deve ter no mínimo 12 caracteres.");
            u.setPasswordHash(encoder.encode(req.password()));
            // Reset por administrador: exige troca no próximo acesso e revoga sessões antigas.
            u.setMustChangePassword(true);
            u.setTokenVersion((u.getTokenVersion() == null ? 0 : u.getTokenVersion()) + 1);
        }
        if (req.active() != null) {
            if (!req.active() && u.getRole() == User.Role.ADMIN)
                throw new ApiException.Rule("Não é possível desativar um administrador.");
            u.setActive(req.active());
        }
        User saved = users.save(u);
        sessionRevocation.bumpTokenVersion(saved.getEmail(), saved.getTokenVersion());
        sessionRevocation.setUserDisabled(saved.getEmail(), !saved.isActive());
        return UserDTO.of(saved);
    }
}
