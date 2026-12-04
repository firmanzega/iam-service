package id.osprey.iamservice.domain.mfa;

import id.osprey.iamservice.domain.shared.DomainException;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * TOTP multi-factor authentication device for a single user.
 *
 * MFA is optional per user (opt-in). When enabled, login requires a valid
 * 6-digit TOTP code (RFC 6238) in addition to the password.
 *
 * Backup codes are single-use, stored as SHA-256 hashes, and shown to the
 * user exactly once at enrollment time.
 *
 * Domain class: no framework imports, no JPA annotations. Mapping to the
 * database is handled by the infrastructure layer (MfaDeviceJpaEntity).
 */
public class MfaDevice {

    /** Number of backup codes generated at enrollment. */
    public static final int BACKUP_CODE_COUNT = 8;

    /** Length of each backup code in characters. */
    public static final int BACKUP_CODE_LENGTH = 16;

    private Long id;
    private Long userId;
    private Long tenantId;
    private String secretKey; // Base32-encoded TOTP secret
    private boolean enabled;
    private Instant createdAt;
    private Instant lastVerifiedAt;
    private final Set<String> backupCodeHashes = new LinkedHashSet<>();

    protected MfaDevice() {
    }

    /**
     * Creates a new MFA device enrollment with a generated secret and backup
     * code hashes. Not yet enabled; activation happens after successful TOTP
     * verification via {@link #enable()}.
     *
     * @param userId         owning user
     * @param tenantId       owning tenant
     * @param secretKey      Base32-encoded TOTP secret
     * @param backupCodes    pre-computed SHA-256 hashes of backup codes
     */
    public MfaDevice(Long userId, Long tenantId, String secretKey,
                     Set<String> backupCodes) {
        this.userId = userId;
        this.tenantId = tenantId;
        this.secretKey = secretKey;
        this.enabled = false;
        this.createdAt = Instant.now();
        if (backupCodes != null) {
            this.backupCodeHashes.addAll(backupCodes);
        }
    }

    /**
     * Activates the MFA device. Callable only after a successful TOTP
     * verification during enrollment.
     */
    public void enable() {
        this.enabled = true;
    }

    /**
     * Disables the MFA device and clears all backup codes.
     */
    public void disable() {
        this.enabled = false;
        this.backupCodeHashes.clear();
    }

    /**
     * Marks a backup code as consumed. The caller must supply the SHA-256
     * hash of the code.
     *
     * @param backupCodeHash SHA-256 hash of the backup code
     * @throws DomainException if the code hash is not found (already used or
     *                         never existed)
     */
    public void consumeBackupCode(String backupCodeHash) {
        if (!backupCodeHashes.remove(backupCodeHash)) {
            throw new DomainException(
                    DomainException.Reason.INVALID_CREDENTIALS,
                    "Backup code is invalid or already used");
        }
    }

    /**
     * Checks whether a backup code hash exists and has not been consumed yet.
     */
    public boolean hasBackupCode(String backupCodeHash) {
        return backupCodeHashes.contains(backupCodeHash);
    }

    public Long getId() {
        return id;
    }

    public Long getUserId() {
        return userId;
    }

    public Long getTenantId() {
        return tenantId;
    }

    public String getSecretKey() {
        return secretKey;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getLastVerifiedAt() {
        return lastVerifiedAt;
    }

    public Set<String> getBackupCodeHashes() {
        return Collections.unmodifiableSet(backupCodeHashes);
    }

    public int getRemainingBackupCodes() {
        return backupCodeHashes.size();
    }

    /**
     * Sets the database-generated id. Used only by the infrastructure layer
     * when mapping a JPA entity back to the domain object.
     */
    public void setId(Long id) {
        this.id = id;
    }

    /**
     * Sets the creation timestamp. Used only by the infrastructure layer when
     * mapping a JPA entity back to the domain object.
     */
    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    /**
     * Sets the last verification timestamp. Used only by the infrastructure
     * layer when mapping a JPA entity back to the domain object.
     */
    public void setLastVerifiedAt(Instant now) {
        this.lastVerifiedAt = now;
    }

    /**
     * Sets the backup code hashes. Used only by the infrastructure layer when
     * mapping a JPA entity back to the domain object.
     */
    public void setBackupCodeHashes(Set<String> hashes) {
        this.backupCodeHashes.clear();
        if (hashes != null) {
            this.backupCodeHashes.addAll(hashes);
        }
    }
}
