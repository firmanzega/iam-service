package id.osprey.iamservice.domain.auth;

import java.util.UUID;

/**
 * Port for verifying a short-lived MFA challenge token.
 *
 * The challenge token is issued after correct password when the account has
 * MFA enabled. It carries userId, tenantId, and sessionId, and cannot be used
 * as a Bearer credential.
 */
public interface MfaChallengeVerifier {

    /**
     * Verifies signature, issuer, expiry, and `token_type=mfa_challenge`.
     *
     * @param rawToken the challenge token
     * @return verified claims
     * @throws id.osprey.iamservice.domain.shared.DomainException if invalid
     */
    MfaChallengeClaims verify(String rawToken);

    /**
     * Claims extracted from a verified MFA challenge token.
     *
     * @param userId    account id (`sub`)
     * @param tenantId  owning tenant (`tenant_id`)
     * @param sessionId session opened at login (`session_id`)
     */
    record MfaChallengeClaims(Long userId, Long tenantId, UUID sessionId) {
    }
}
