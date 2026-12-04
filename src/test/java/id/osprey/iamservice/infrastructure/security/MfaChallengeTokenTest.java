package id.osprey.iamservice.infrastructure.security;

import id.osprey.iamservice.config.IamProperties;
import id.osprey.iamservice.config.JwtKeyRing;
import id.osprey.iamservice.config.TokenClaims;
import id.osprey.iamservice.domain.auth.MfaChallengeVerifier;
import id.osprey.iamservice.domain.auth.TokenSettings;
import id.osprey.iamservice.domain.shared.DomainException;
import id.osprey.iamservice.domain.user.Role;
import id.osprey.iamservice.domain.user.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MfaChallengeTokenTest {

    private static final String SECRET = "secret-rahasia-yang-cukup-panjang-1234567890";
    private static final String ISSUER = "iam-service";

    private JwtKeyRing keyRing;
    private JwtTokenService issuer;
    private MfaChallengeVerifier verifier;

    @BeforeEach
    void setUp() {
        IamProperties properties = new IamProperties(
                new IamProperties.Jwt(SECRET, ISSUER,
                        Duration.ofMinutes(15), Duration.ofDays(7), null),
                new IamProperties.Cors(List.of("http://localhost:3000")),
                new IamProperties.Login(5, Duration.ofMinutes(15)),
                new IamProperties.RateLimit(20, Duration.ofMinutes(1), Duration.ofMinutes(10)),
                new IamProperties.RefreshTokenCleanup(true, Duration.ofHours(1)),
                new IamProperties.SessionCleanup(true, Duration.ofHours(1)),
                new IamProperties.SecurityRejectionStats(true, Duration.ofDays(30), Duration.ofHours(1)),
                null);
        keyRing = new JwtKeyRing(properties);
        TokenSettings settings = new TokenSettings(ISSUER, Duration.ofMinutes(15), Duration.ofDays(7));
        issuer = new JwtTokenService(keyRing.encoder(), keyRing, settings);
        verifier = new JwtMfaChallengeVerifier(keyRing);
    }

    private User user() {
        return new User(1L, 10L, "alice", "alice@example.com", "hash", true, 0, null,
                null, null, 0L, Set.of(new Role(2L, "USER")));
    }

    @Test
    void issuedChallengeToken_isVerifiedWithExpectedClaims() {
        UUID sessionId = UUID.randomUUID();
        String token = issuer.issueMfaChallenge(user(), sessionId);
        assertNotNull(token);

        // Bearer decoder rejects it (it requires token_type=access)
        JwtDecoder bearerDecoder = keyRing.decoder();
        assertThrows(Exception.class, () -> bearerDecoder.decode(token));

        MfaChallengeVerifier.MfaChallengeClaims claims = verifier.verify(token);
        assertEquals(1L, claims.userId());
        assertEquals(10L, claims.tenantId());
        assertEquals(sessionId, claims.sessionId());
    }

    @Test
    void verify_invalidToken_throwsDomainException() {
        assertThrows(DomainException.class, () -> verifier.verify("not-a-jwt"));
        assertThrows(DomainException.class, () -> verifier.verify(null));
    }

    @Test
    void verify_accessToken_isRejected() {
        User user = user();
        String accessToken = issuer.issueAccessToken(user, UUID.randomUUID());
        assertThrows(DomainException.class, () -> verifier.verify(accessToken));
    }

    @Test
    void issuedChallengeToken_carriesPurposeClaim() {
        String token = issuer.issueMfaChallenge(user(), UUID.randomUUID());
        Jwt jwt = keyRing.mfaChallengeDecoder().decode(token);
        assertEquals(TokenClaims.PURPOSE_MFA_CHALLENGE,
                jwt.getClaimAsString(TokenClaims.TOKEN_TYPE));
        assertEquals(TokenClaims.PURPOSE_MFA_CHALLENGE,
                jwt.getClaimAsString(TokenClaims.PURPOSE));
    }
}
