package id.osprey.iamservice.domain.mfa;

import java.util.Optional;

/**
 * Port for MFA device storage. All queries are tenant-scoped: a caller can
 * only read/modify MFA devices belonging to the current tenant context.
 */
public interface MfaRepository {

    /**
     * Saves an MFA device (insert or update).
     */
    MfaDevice save(MfaDevice device);

    /**
     * Finds the MFA device for a user within the current tenant.
     *
     * @return the device if present and enabled, or empty
     */
    Optional<MfaDevice> findByUserId(Long userId);

    /**
     * Deletes the MFA device for a user (used when disabling MFA).
     */
    void deleteByUserId(Long userId);
}
