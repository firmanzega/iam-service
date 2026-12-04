package id.osprey.iamservice.domain.auth;

import id.osprey.iamservice.domain.shared.DomainException;

import java.time.Instant;
import java.util.UUID;

/**
 * One-time email verification invite for self-registration.
 *
 * A calon pengguna registers via POST /v1/auth/register. The server creates
 * a RegistrationInvite with a random token, the target email, and a 24-hour
 * expiry. The invite is sent by email; opening the verification link
 * (GET /v1/auth/register/verify?token=...) activates the account.
 *
 * Invites are single-use and tenant-scoped (username/email uniqueness is
 * per tenant via existing UNIQUE(tenant_id, username|email) constraints).
 */
public class RegistrationInvite {

    private final Long id;
    private final String token;
    private final String email;
    private final String passwordHash;
    private final Long tenantId;
    private final Instant expiresAt;
    private Instant usedAt;

    protected RegistrationInvite() {
        this(null, null, null, null, null, null, null);
    }

    public RegistrationInvite(String email, String passwordHash, Long tenantId,
                              Instant expiresAt) {
        this(null, UUID.randomUUID().toString(), email, passwordHash, tenantId, expiresAt, null);
    }

    public RegistrationInvite(Long id, String token, String email, String passwordHash,
                              Long tenantId, Instant expiresAt, Instant usedAt) {
        this.id = id;
        this.token = token;
        this.email = email;
        this.passwordHash = passwordHash;
        this.tenantId = tenantId;
        this.expiresAt = expiresAt;
        this.usedAt = usedAt;
    }

    /**
     * Marks this invite as used. Throws if already used or expired.
     *
     * @param now current time
     * @throws DomainException if already used or expired
     */
    public void markUsed(Instant now) {
        if (usedAt != null) {
            throw new DomainException(
                    DomainException.Reason.CONFLICT,
                    "Registration invite already used");
        }
        if (expiresAt != null && now.isAfter(expiresAt)) {
            throw new DomainException(
                    DomainException.Reason.CONFLICT,
                    "Registration invite expired");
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

    public String getEmail() {
        return email;
    }

    public String getPasswordHash() {
        return passwordHash;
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
