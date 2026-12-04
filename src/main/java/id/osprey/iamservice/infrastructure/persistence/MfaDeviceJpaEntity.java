package id.osprey.iamservice.infrastructure.persistence;

import id.osprey.iamservice.domain.mfa.MfaDevice;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Entitas JPA untuk tabel mfa_devices.
 *
 * Pemetaan tabel dan kolom adalah urusan lapisan infrastruktur. Objek domain
 * yang setara ada di id.osprey.iamservice.domain.mfa.MfaDevice.
 *
 * Backup code hashes disimpan sebagai array teks (PostgreSQL text[]) untuk
 * menghindari tabel anak tambahan. Setiap hash adalah SHA-256 dari kode
 * cadangan yang ditampilkan sekali saat enroll.
 */
@Entity
@Table(name = "mfa_devices")
public class MfaDeviceJpaEntity {

    @Id
    @Column(name = "id")
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "tenant_id", nullable = false)
    private Long tenantId;

    @Column(name = "secret_key", nullable = false, length = 64)
    private String secretKey;

    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "last_verified_at")
    private Instant lastVerifiedAt;

    @Column(name = "backup_code_hashes", columnDefinition = "text[]")
    private Set<String> backupCodeHashes = new LinkedHashSet<>();

    protected MfaDeviceJpaEntity() {
    }

    public MfaDeviceJpaEntity(Long id, Long userId, Long tenantId,
                              String secretKey, boolean enabled,
                              Instant createdAt, Instant lastVerifiedAt,
                              Set<String> backupCodeHashes) {
        this.id = id;
        this.userId = userId;
        this.tenantId = tenantId;
        this.secretKey = secretKey;
        this.enabled = enabled;
        this.createdAt = createdAt;
        this.lastVerifiedAt = lastVerifiedAt;
        this.backupCodeHashes = backupCodeHashes != null
                ? new LinkedHashSet<>(backupCodeHashes)
                : new LinkedHashSet<>();
    }

    public void applyFrom(MfaDevice domain) {
        this.userId = domain.getUserId();
        this.tenantId = domain.getTenantId();
        this.secretKey = domain.getSecretKey();
        this.enabled = domain.isEnabled();
        this.lastVerifiedAt = domain.getLastVerifiedAt();
        this.backupCodeHashes = new LinkedHashSet<>(domain.getBackupCodeHashes());
        if (domain.getCreatedAt() != null && this.createdAt == null) {
            this.createdAt = domain.getCreatedAt();
        }
    }

    public MfaDevice toDomain() {
        MfaDevice device = new MfaDevice(userId, tenantId, secretKey, backupCodeHashes);
        device.setId(id);
        device.setCreatedAt(createdAt);
        device.setLastVerifiedAt(lastVerifiedAt);
        if (enabled) {
            device.enable();
        }
        return device;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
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

    public String getSecretKey() {
        return secretKey;
    }

    public void setSecretKey(String secretKey) {
        this.secretKey = secretKey;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getLastVerifiedAt() {
        return lastVerifiedAt;
    }

    public void setLastVerifiedAt(Instant lastVerifiedAt) {
        this.lastVerifiedAt = lastVerifiedAt;
    }

    public Set<String> getBackupCodeHashes() {
        return new LinkedHashSet<>(backupCodeHashes);
    }

    public void setBackupCodeHashes(Set<String> backupCodeHashes) {
        this.backupCodeHashes = backupCodeHashes != null
                ? new LinkedHashSet<>(backupCodeHashes)
                : new LinkedHashSet<>();
    }
}
