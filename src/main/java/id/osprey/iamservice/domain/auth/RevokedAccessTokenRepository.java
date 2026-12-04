package id.osprey.iamservice.domain.auth;

import java.time.Instant;
import java.util.Optional;

/**
 * Port for revoked access token storage (blocklist).
 *
 * Entries are keyed by JWT `jti` and short-lived (15-minute access token TTL).
 * All queries are tenant-scoped.
 */
public interface RevokedAccessTokenRepository {

    /** Saves a revoked token entry (insert or update). */
    RevokedAccessToken save(RevokedAccessToken entry);

    /** Finds a revoked entry by jti within the current tenant. */
    Optional<RevokedAccessToken> findByJti(String jti);

    /** Revokes all active access tokens of a user (adds their jti values). */
    void revokeAllForUser(Long userId);

    /** Deletes expired entries (cleanup job). */
    void deleteExpired(Instant before);
}
