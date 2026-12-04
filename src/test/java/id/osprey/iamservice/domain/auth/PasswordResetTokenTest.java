package id.osprey.iamservice.domain.auth;

import id.osprey.iamservice.domain.shared.DomainException;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PasswordResetTokenTest {

    @Test
    void newToken_hasTokenAndIsNotUsed() {
        Instant expires = Instant.now().plusSeconds(3600);
        PasswordResetToken token = new PasswordResetToken(1L, 2L, expires);

        assertTrue(token.getToken() != null);
        assertEquals(1L, token.getUserId());
        assertEquals(2L, token.getTenantId());
        assertEquals(expires, token.getExpiresAt());
        assertFalse(token.isUsed());
        assertFalse(token.isExpired(Instant.now()));
    }

    @Test
    void markUsed_valid_setsUsedAt() {
        PasswordResetToken token = new PasswordResetToken(
                1L, "t", 1L, 2L, Instant.now().plusSeconds(3600), null);
        Instant now = Instant.now();
        token.markUsed(now);
        assertTrue(token.isUsed());
        assertEquals(now, token.getUsedAt());
        assertEquals(1L, token.getId());
        assertEquals("t", token.getToken());
    }

    @Test
    void markUsed_alreadyUsed_throws() {
        PasswordResetToken token = new PasswordResetToken(
                1L, "t", 1L, 2L, Instant.now().plusSeconds(3600), Instant.now());
        assertThrows(DomainException.class, () -> token.markUsed(Instant.now()));
    }

    @Test
    void markUsed_expired_throws() {
        PasswordResetToken token = new PasswordResetToken(
                1L, "t", 1L, 2L, Instant.now().minusSeconds(60), null);
        assertTrue(token.isExpired(Instant.now()));
        assertThrows(DomainException.class, () -> token.markUsed(Instant.now()));
    }
}
