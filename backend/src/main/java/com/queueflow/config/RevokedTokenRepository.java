package com.queueflow.config;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;

public interface RevokedTokenRepository extends JpaRepository<RevokedToken, String> {
    List<RevokedToken> findByExpiresAtAfter(Instant now);
    long deleteByExpiresAtBefore(Instant cutoff);
}
