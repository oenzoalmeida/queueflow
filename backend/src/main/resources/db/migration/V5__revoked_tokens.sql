-- Revogação individual de tokens JWT (logout e invalidação pontual).
-- O filtro HTTP e o handshake WebSocket consultam esta lista além do token_version.
CREATE TABLE revoked_tokens (
    jti VARCHAR(64) PRIMARY KEY,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL
);

-- Limpeza periódica dos registros já expirados.
CREATE INDEX idx_revoked_tokens_expires_at ON revoked_tokens (expires_at);
