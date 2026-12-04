package id.osprey.iamservice.domain.auth;

import java.time.Instant;

/**
 * Revoked access token entry, keyed by JWT `jti` claim.
 *
 * Access tokens are stateless JWTs; they cannot be revoked directly once
 * issued. This table stores the `jti` of revoked access tokens so a filter
 * can reject them immediately (before Bearer token validation).
 *
 * Entries are short-lived (matching the 15-minute access token TTL) and are
 * cleaned up by a scheduled job.
 */
public class RevokedAccessToken {

    private final String jti;
    private final Long userId;
    private final Long tenantId;
    private final Instant expiresAt;
    private final Instant createdAt;

    protected RevokedAccessToken() {
        this(null, null, null, null, null);
    }

    public RevokedAccessToken(String jti, Long userId, Long tenantId,
                              Instant expiresAt, Instant createdAt) {
        this.jti = jti;
        this.userId = userId;
        this.tenantId = tenantId;
        this.expiresAt = expiresAt;
        this.createdAt = createdAt;
    }

    public boolean isExpired(Instant now) {
        return expiresAt != null && now.isAfter(expiresAt);
    }

    public String getJti() {
        return jti;
    }

    public Long getUserId() {
        return userId;
    }

    public Long getTenantId() {
        return tenantId;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
