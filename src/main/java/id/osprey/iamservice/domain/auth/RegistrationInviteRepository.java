package id.osprey.iamservice.domain.auth;

import java.time.Instant;
import java.util.Optional;

/**
 * Port for RegistrationInvite storage. Invites are tenant-scoped and
 * single-use.
 */
public interface RegistrationInviteRepository {

    /** Saves an invite (insert or update). */
    RegistrationInvite save(RegistrationInvite invite);

    /** Finds an invite by token within the current tenant. */
    Optional<RegistrationInvite> findByToken(String token);

    /** Deletes expired invites (cleanup job). */
    void deleteExpired(Instant before);
}
