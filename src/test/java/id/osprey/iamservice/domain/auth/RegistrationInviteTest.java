package id.osprey.iamservice.domain.auth;

import id.osprey.iamservice.domain.shared.DomainException;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RegistrationInviteTest {

    @Test
    void newInvite_hasTokenAndIsNotUsed() {
        Instant expires = Instant.now().plusSeconds(3600);
        RegistrationInvite invite = new RegistrationInvite(
                "alice@example.com", "hashed", 1L, expires);

        assertTrue(invite.getToken() != null);
        assertEquals("alice@example.com", invite.getEmail());
        assertEquals("hashed", invite.getPasswordHash());
        assertEquals(1L, invite.getTenantId());
        assertEquals(expires, invite.getExpiresAt());
        assertFalse(invite.isUsed());
        assertFalse(invite.isExpired(Instant.now()));
    }

    @Test
    void markUsed_valid_setsUsedAt() {
        RegistrationInvite invite = new RegistrationInvite(
                1L, "t", "alice@example.com", "hashed", 1L,
                Instant.now().plusSeconds(3600), null);
        Instant now = Instant.now();
        invite.markUsed(now);
        assertTrue(invite.isUsed());
        assertEquals(now, invite.getUsedAt());
    }

    @Test
    void markUsed_alreadyUsed_throws() {
        RegistrationInvite invite = new RegistrationInvite(
                1L, "t", "alice@example.com", "hashed", 1L,
                Instant.now().plusSeconds(3600), Instant.now());
        assertThrows(DomainException.class, () -> invite.markUsed(Instant.now()));
    }

    @Test
    void markUsed_expired_throws() {
        RegistrationInvite invite = new RegistrationInvite(
                1L, "t", "alice@example.com", "hashed", 1L,
                Instant.now().minusSeconds(60), null);
        assertTrue(invite.isExpired(Instant.now()));
        assertThrows(DomainException.class, () -> invite.markUsed(Instant.now()));
    }
}
