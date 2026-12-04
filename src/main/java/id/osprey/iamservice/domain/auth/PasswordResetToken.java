package id.osprey.iamservice.domain.auth;

import id.osprey.iamservice.domain.shared.DomainException;

import java.time.Instant;

/**
 * Single-use password reset token for forgot-password flow (ADR-0029).
 *
 * A user requests forgot-password via POST /v1/auth/forgot-password. The
 * server creates a PasswordResetToken with a random token, the user id, and
 * a 1-hour expiry. The reset link is sent by email. Opening the link and
 * submitting POST /v1/auth/reset-password with the token + new password
 * activates the reset.
 *
 * Token is single-use and expires after 1 hour. On success, all sessions
 * and refresh tokens of the user are revoked.
 */
public class PasswordResetToken {

    private final Long id;
    private final String token;
    private final Long userId;
    private final Long tenantId;
    private final Instant expiresAt;
    private Instant usedAt;

    protected PasswordResetToken() {
        this(null, null, null, null, null, null);
    }

    public PasswordResetToken(Long userId, Long tenantId, Instant expiresAt) {
        this(null, java.util.UUID.randomUUID().toString(), userId, tenantId, expiresAt, null);
    }

    public PasswordResetToken(Long id, String token, Long userId, Long tenantId,
                              Instant expiresAt, Instant usedAt) {
        this.id = id;
        this.token = token;
        this.userId = userId;
        this.tenantId = tenantId;
        this.expiresAt = expiresAt;
        this.usedAt = usedAt;
    }

    public void markUsed(Instant now) {
        if (usedAt != null) {
            throw new DomainException(
                    DomainException.Reason.CONFLICT,
                    "Password reset token already used");
        }
        if (expiresAt != null && now.isAfter(expiresAt)) {
            throw new DomainException(
                    DomainException.Reason.CONFLICT,
                    "Password reset token expired");
        }
        this.usedAt = now;
    }

    public boolean isExpired(Instant now) {
        return expiresAt != null && now.isAfter(expiresAt);
    }

    public boolean isUsed() {
        return usedAt != null;
    }

    public Long getId() {
        return id;
    }

    public String getToken() {
        return token;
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

    public Instant getUsedAt() {
        return usedAt;
    }
}
