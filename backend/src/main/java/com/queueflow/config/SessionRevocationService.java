package com.queueflow.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.PostConstruct;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Ponto único de revogação de sessões (HTTP e WebSocket).
 *
 * Três mecanismos complementares:
 *  - jti na lista de revogação (persistida): logout revoga somente o token apresentado;
 *  - token_version por usuário (já existente no banco): troca/reset de senha e
 *    "revogar sessões" invalidam TODOS os tokens anteriores; o espelho em memória
 *    (minValidTv) deixa a entrega WebSocket parar no mesmo instante, sem consulta por frame;
 *  - desativação de conta: derruba entregas WebSocket do usuário imediatamente.
 *
 * O estado em memória é seguro porque a aplicação roda em instância única; a parte
 * persistente (jti) é recarregada no boot para sobreviver a reinícios.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class SessionRevocationService {

    private final RevokedTokenRepository revokedTokens;

    private final Set<String> revokedJti = ConcurrentHashMap.newKeySet();
    private final Map<String, Integer> minValidTv = new ConcurrentHashMap<>();
    private final Set<String> disabledUsers = ConcurrentHashMap.newKeySet();

    /** Sessões STOMP autenticadas: sessionId -> credencial validada no CONNECT. */
    private final Map<String, WsCredential> wsSessions = new ConcurrentHashMap<>();

    public record WsCredential(String email, int tokenVersion, String jti) {}

    @PostConstruct
    void loadPersistedRevocations() {
        revokedTokens.findByExpiresAtAfter(Instant.now())
                .forEach(rt -> revokedJti.add(rt.getJti()));
        log.info("revoked_tokens carregados: {}", revokedJti.size());
    }

    // ---------- revogação por token (logout) ----------

    @Transactional
    public void revokeToken(String jti, Instant expiresAt) {
        if (jti == null || jti.isBlank() || expiresAt == null) return;
        if (expiresAt.isBefore(Instant.now())) return; // já expirou naturalmente
        revokedTokens.save(new RevokedToken(jti, expiresAt));
        revokedJti.add(jti);
    }

    public boolean isTokenRevoked(String jti) {
        return jti != null && revokedJti.contains(jti);
    }

    // ---------- revogação por usuário (token_version / desativação) ----------

    /** Chamado logo após incrementar users.token_version no banco. */
    public void bumpTokenVersion(String email, int newVersion) {
        if (email == null) return;
        minValidTv.merge(email.toLowerCase(), newVersion, Math::max);
    }

    public void setUserDisabled(String email, boolean disabled) {
        if (email == null) return;
        if (disabled) disabledUsers.add(email.toLowerCase());
        else disabledUsers.remove(email.toLowerCase());
    }

    /** true quando a credencial (tv+jti) capturada no CONNECT ainda é válida. */
    public boolean isWsCredentialValid(String email, int tokenVersion, String jti) {
        if (email == null) return false;
        String key = email.toLowerCase();
        if (disabledUsers.contains(key)) return false;
        if (isTokenRevoked(jti)) return false;
        Integer min = minValidTv.get(key);
        return min == null || tokenVersion >= min;
    }

    // ---------- registro das sessões WebSocket ----------

    public void registerWsSession(String sessionId, String email, int tokenVersion, String jti) {
        if (sessionId != null) wsSessions.put(sessionId, new WsCredential(email, tokenVersion, jti));
    }

    public void unregisterWsSession(String sessionId) {
        if (sessionId != null) wsSessions.remove(sessionId);
    }

    /** false = entrega ao cliente deve ser suprimida (sessão revogada/desativada). */
    public boolean wsDeliveryAllowed(String sessionId) {
        WsCredential cred = sessionId == null ? null : wsSessions.get(sessionId);
        if (cred == null) return true; // sessão anônima (só /topic/display, público)
        return isWsCredentialValid(cred.email(), cred.tokenVersion(), cred.jti());
    }

    // ---------- manutenção ----------

    /** Remove revogações cujo token já teria expirado naturalmente. */
    @Scheduled(fixedDelayString = "PT1H")
    @Transactional
    public void purgeExpired() {
        long removed = revokedTokens.deleteByExpiresAtBefore(Instant.now());
        if (removed > 0) log.info("revoked_tokens expirados removidos: {}", removed);
        revokedJti.removeIf(jti -> !revokedTokens.existsById(jti));
    }
}
