package id.osprey.iamservice.infrastructure.persistence;

import id.osprey.iamservice.domain.auth.RevokedAccessToken;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Entitas JPA untuk tabel revoked_access_tokens.
 *
 * Pemetaan tabel dan kolom adalah urusan lapisan infrastruktur. Objek domain
 * yang setara ada di id.osprey.iamservice.domain.auth.RevokedAccessToken.
 */
@Entity
@Table(name = "revoked_access_tokens")
public class RevokedAccessTokenJpaEntity {

    @Id
    @Column(name = "jti", length = 64)
    private String jti;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "tenant_id", nullable = false)
    private Long tenantId;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected RevokedAccessTokenJpaEntity() {
    }

    public RevokedAccessTokenJpaEntity(String jti, Long userId, Long tenantId,
                                       Instant expiresAt, Instant createdAt) {
        this.jti = jti;
        this.userId = userId;
        this.tenantId = tenantId;
        this.expiresAt = expiresAt;
        this.createdAt = createdAt;
    }

    public void applyFrom(RevokedAccessToken domain) {
        this.userId = domain.getUserId();
        this.tenantId = domain.getTenantId();
        this.expiresAt = domain.getExpiresAt();
        this.createdAt = domain.getCreatedAt();
    }

    public RevokedAccessToken toDomain() {
        return new RevokedAccessToken(jti, userId, tenantId, expiresAt, createdAt);
    }

    public String getJti() {
        return jti;
    }

    public void setJti(String jti) {
        this.jti = jti;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public Long getTenantId() {
        return tenantId;
    }

    public void setTenantId(Long tenantId) {
        this.tenantId = tenantId;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(Instant expiresAt) {
        this.expiresAt = expiresAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
