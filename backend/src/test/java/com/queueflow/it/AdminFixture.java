package com.queueflow.it;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Map;

/** Administrador exclusivo da base descartável de integração, criado sem HTTP. */
final class AdminFixture {
    static final String EMAIL = "admin@test.io";
    static final String PASSWORD = "Secret1!23456";

    private AdminFixture() {}

    static Map<String, String> loginBody(JdbcTemplate jdbc, PasswordEncoder encoder) {
        jdbc.update("""
                INSERT INTO users (name, email, password_hash, role, active, created_at)
                VALUES (?, ?, ?, 'ADMIN', true, now()) ON CONFLICT (email) DO NOTHING
                """, "Admin de integração", EMAIL, encoder.encode(PASSWORD));
        return Map.of("email", EMAIL, "password", PASSWORD);
    }
}
