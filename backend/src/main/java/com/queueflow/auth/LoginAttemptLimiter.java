package com.queueflow.auth;

import com.queueflow.common.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Limite de tentativas de login POR CONTA (complementar ao limite por IP do
 * RateLimitFilter): um atacante com muitos IPs não consegue mais que
 * app.ratelimit.login-account-limit tentativas/minuto contra a mesma conta.
 * Em memória (instância única), janela fixa; desligado junto com app.ratelimit.enabled.
 */
@Component
public class LoginAttemptLimiter {

    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();

    private final boolean enabled;
    private final int limitPerMinute;
    private final long windowMs;

    private record Window(AtomicLong start, AtomicInteger count) {}

    public LoginAttemptLimiter(
            @Value("${app.ratelimit.enabled:true}") boolean enabled,
            @Value("${app.ratelimit.login-account-limit:10}") int limitPerMinute,
            @Value("${app.ratelimit.window-seconds:60}") long windowSeconds) {
        this.enabled = enabled;
        this.limitPerMinute = limitPerMinute;
        this.windowMs = windowSeconds * 1000L;
    }

    /** Lança 429 quando a conta estoura a cota na janela corrente. */
    public void check(String email) {
        if (!enabled || email == null) return;
        String key = email.trim().toLowerCase();
        if (key.isEmpty()) return;
        long now = System.currentTimeMillis();
        Window w = windows.computeIfAbsent(key, k -> new Window(new AtomicLong(now), new AtomicInteger(0)));
        long start = w.start().get();
        if (now - start >= windowMs) {
            if (w.start().compareAndSet(start, now)) w.count().set(0);
        }
        if (windows.size() > 10_000) {
            windows.entrySet().removeIf(e -> now - e.getValue().start().get() >= windowMs);
        }
        if (w.count().incrementAndGet() > limitPerMinute) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,
                    "Muitas tentativas de login para esta conta. Tente novamente em instantes.");
        }
    }
}
