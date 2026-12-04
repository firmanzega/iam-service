package id.osprey.iamservice.infrastructure.persistence;

import id.osprey.iamservice.domain.auth.RegistrationInvite;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
/**
 * Entitas JPA untuk tabel registration_invites.
 *
 * Pemetaan tabel dan kolom adalah urusan lapisan infrastruktur. Objek domain
 * yang setara ada di id.osprey.iamservice.domain.auth.RegistrationInvite.
 */
@Entity
@Table(name = "registration_invites")
public class RegistrationInviteJpaEntity {

    @Id
    @Column(name = "id")
    private Long id;

    @Column(name = "token", nullable = false, length = 64, unique = true)
    private String token;

    @Column(name = "email", nullable = false, length = 100)
    private String email;

    @Column(name = "password_hash", nullable = false, length = 250)
    private String passwordHash;

    @Column(name = "tenant_id", nullable = false)
    private Long tenantId;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "used_at")
    private Instant usedAt;

    protected RegistrationInviteJpaEntity() {
    }

    public RegistrationInviteJpaEntity(Long id, String token, String email,
                                       String passwordHash, Long tenantId,
                                       Instant expiresAt, Instant usedAt) {
        this.id = id;
        this.token = token;
        this.email = email;
        this.passwordHash = passwordHash;
        this.tenantId = tenantId;
        this.expiresAt = expiresAt;
        this.usedAt = usedAt;
    }

    public void applyFrom(RegistrationInvite domain) {
        this.token = domain.getToken();
        this.email = domain.getEmail();
        this.passwordHash = domain.getPasswordHash();
        this.tenantId = domain.getTenantId();
        this.expiresAt = domain.getExpiresAt();
        this.usedAt = domain.getUsedAt();
    }

    public RegistrationInvite toDomain() {
        return new RegistrationInvite(
                id, token, email, passwordHash, tenantId, expiresAt, usedAt);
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

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public void setPasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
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
