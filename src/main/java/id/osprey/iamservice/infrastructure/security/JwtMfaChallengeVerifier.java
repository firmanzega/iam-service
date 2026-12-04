package id.osprey.iamservice.infrastructure.security;

import id.osprey.iamservice.config.JwtKeyRing;
import id.osprey.iamservice.config.TokenClaims;
import id.osprey.iamservice.domain.auth.MfaChallengeVerifier;
import id.osprey.iamservice.domain.shared.DomainException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Verifies MFA challenge tokens with a dedicated decoder that enforces
 * `token_type=mfa_challenge` (the main Bearer decoder requires `access`).
 */
@Component
public class JwtMfaChallengeVerifier implements MfaChallengeVerifier {

    private final JwtDecoder decoder;

    public JwtMfaChallengeVerifier(JwtKeyRing keyRing) {
        this.decoder = keyRing.mfaChallengeDecoder();
    }

    @Override
    public MfaChallengeClaims verify(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new DomainException(
                    DomainException.Reason.INVALID_CREDENTIALS,
                    "MFA challenge token is required");
        }

        Jwt jwt;
        try {
            jwt = decoder.decode(rawToken);
        } catch (JwtException ex) {
            throw new DomainException(
                    DomainException.Reason.INVALID_CREDENTIALS,
                    "Invalid MFA challenge token");
        }

        Long userId;
        try {
            userId = Long.valueOf(jwt.getSubject());
        } catch (NumberFormatException ex) {
            throw new DomainException(
                    DomainException.Reason.INVALID_CREDENTIALS,
                    "Invalid MFA challenge token subject");
        }

        String tenantClaim = jwt.getClaimAsString(TokenClaims.TENANT_ID);
        Long tenantId = tenantClaim == null ? null : Long.valueOf(tenantClaim);

        String sessionClaim = jwt.getClaimAsString(TokenClaims.SESSION_ID);
        UUID sessionId = null;
        if (sessionClaim != null && !sessionClaim.isBlank()) {
            try {
                sessionId = UUID.fromString(sessionClaim);
            } catch (IllegalArgumentException ex) {
                sessionId = null;
            }
        }

        return new MfaChallengeClaims(userId, tenantId, sessionId);
    }
}
