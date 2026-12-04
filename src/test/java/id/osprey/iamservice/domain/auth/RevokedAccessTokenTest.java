package id.osprey.iamservice.domain.auth;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RevokedAccessTokenTest {

    @Test
    void values_areExposed() {
        Instant now = Instant.now();
        Instant exp = now.plusSeconds(900);
        RevokedAccessToken entry = new RevokedAccessToken("jti-1", 1L, 2L, exp, now);

        assertEquals("jti-1", entry.getJti());
        assertEquals(1L, entry.getUserId());
        assertEquals(2L, entry.getTenantId());
        assertEquals(exp, entry.getExpiresAt());
        assertEquals(now, entry.getCreatedAt());
        assertFalse(entry.isExpired(now));
        assertTrue(entry.isExpired(exp.plusSeconds(1)));
    }
}
