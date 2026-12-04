-- Access token blocklist (ADR-0031).
--
-- Table revoked_access_tokens stores revoked access tokens keyed by JWT
-- `jti` claim. Entries are short-lived (matching the 15-minute access token
-- TTL) and are cleaned up by a scheduled job.
--
-- Columns:
--   jti:         JWT ID (primary key, from the token's jti claim)
--   user_id:     user whose token was revoked
--   tenant_id:   internal tenant; all queries filter on this column
--   expires_at:  when the original token would have expired
--   created_at:  when the revocation was recorded
--
-- A special entry with jti = 'all:user:{userId}' marks that ALL access
-- tokens of the user are revoked (ADMIN-initiated).

CREATE TABLE IF NOT EXISTS revoked_access_tokens (
    jti VARCHAR(64) PRIMARY KEY,
    user_id BIGINT NOT NULL,
    tenant_id BIGINT NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT revoked_access_tokens_tenant_id_fk
        FOREIGN KEY (tenant_id) REFERENCES tenants(id) ON DELETE CASCADE,
    CONSTRAINT revoked_access_tokens_user_id_fk
        FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_revoked_access_tokens_tenant_id
    ON revoked_access_tokens (tenant_id);

CREATE INDEX IF NOT EXISTS idx_revoked_access_tokens_user_tenant
    ON revoked_access_tokens (user_id, tenant_id);

COMMENT ON TABLE revoked_access_tokens IS
    'Access token blocklist (ADR-0031); keyed by JWT jti, tenant-scoped.';
COMMENT ON COLUMN revoked_access_tokens.jti IS
    'JWT jti claim; special value all:user:{id} means all tokens of the user.';
