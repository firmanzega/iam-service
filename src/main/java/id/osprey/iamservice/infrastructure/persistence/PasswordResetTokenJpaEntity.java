package id.osprey.iamservice.infrastructure.persistence;

import id.osprey.iamservice.domain.auth.PasswordResetToken;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Entitas JPA untuk tabel password_reset_tokens.
 *
 * Pemetaan tabel dan kolom adalah urusan lapisan infrastruktur. Objek domain
 * yang setara ada di id.osprey.iamservice.domain.auth.PasswordResetToken.
 */
@Entity
@Table(name = "password_reset_tokens")
public class PasswordResetTokenJpaEntity {

    @Id
    @Column(name = "id")
    private Long id;

    @Column(name = "token", nullable = false, length = 64, unique = true)
    private String token;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "tenant_id", nullable = false)
    private Long tenantId;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "used_at")
    private Instant usedAt;

    protected PasswordResetTokenJpaEntity() {
    }

    public PasswordResetTokenJpaEntity(Long id, String token, Long userId,
                                       Long tenantId, Instant expiresAt,
                                       Instant usedAt) {
        this.id = id;
        this.token = token;
        this.userId = userId;
        this.tenantId = tenantId;
        this.expiresAt = expiresAt;
        this.usedAt = usedAt;
    }

    public void applyFrom(PasswordResetToken domain) {
        this.token = domain.getToken();
        this.userId = domain.getUserId();
        this.tenantId = domain.getTenantId();
        this.expiresAt = domain.getExpiresAt();
        this.usedAt = domain.getUsedAt();
    }

    public PasswordResetToken toDomain() {
        return new PasswordResetToken(
                id, token, userId, tenantId, expiresAt, usedAt);
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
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

    public Instant getUsedAt() {
        return usedAt;
    }

    public void setUsedAt(Instant usedAt) {
        this.usedAt = usedAt;
    }
}
