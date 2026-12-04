package id.osprey.iamservice.domain.auth;

import java.time.Instant;
import java.util.Optional;

/**
 * Port for PasswordResetToken storage. Tokens are tenant-scoped and
 * single-use.
 */
public interface PasswordResetTokenRepository {

    PasswordResetToken save(PasswordResetToken token);

    Optional<PasswordResetToken> findByToken(String token);

    void deleteExpired(Instant before);
}
