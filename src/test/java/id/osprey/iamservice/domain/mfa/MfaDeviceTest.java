package id.osprey.iamservice.domain.mfa;

import id.osprey.iamservice.domain.shared.DomainException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MfaDeviceTest {

    @Test
    void newDevice_isDisabled() {
        MfaDevice device = new MfaDevice(1L, 2L, "secret", Set.of("hash1", "hash2"));
        assertFalse(device.isEnabled());
        assertEquals(2, device.getRemainingBackupCodes());
        assertEquals(1L, device.getUserId());
        assertEquals(2L, device.getTenantId());
        assertEquals("secret", device.getSecretKey());
        assertTrue(device.getCreatedAt() != null);
    }

    @Test
    void enable_activatesDevice() {
        MfaDevice device = new MfaDevice(1L, 2L, "secret", Set.of());
        device.enable();
        assertTrue(device.isEnabled());
    }

    @Test
    void disable_clearsBackupCodes() {
        MfaDevice device = new MfaDevice(1L, 2L, "secret", Set.of("hash1"));
        device.disable();
        assertFalse(device.isEnabled());
        assertEquals(0, device.getRemainingBackupCodes());
    }

    @Test
    void consumeBackupCode_existingCode_removesIt() {
        MfaDevice device = new MfaDevice(1L, 2L, "secret", Set.of("hash1"));
        assertTrue(device.hasBackupCode("hash1"));
        device.consumeBackupCode("hash1");
        assertFalse(device.hasBackupCode("hash1"));
        assertEquals(0, device.getRemainingBackupCodes());
    }

    @Test
    void consumeBackupCode_unknownCode_throws() {
        MfaDevice device = new MfaDevice(1L, 2L, "secret", Set.of("hash1"));
        assertThrows(DomainException.class, () -> device.consumeBackupCode("unknown"));
    }

    @Test
    void setters_populateReadOnlyFields() {
        MfaDevice device = new MfaDevice(1L, 2L, "secret", Set.of());
        Instant now = Instant.now();
        device.setId(100L);
        device.setCreatedAt(now);
        device.setLastVerifiedAt(now);
        device.setBackupCodeHashes(Set.of("h1", "h2"));
        device.enable();

        assertEquals(100L, device.getId());
        assertEquals(now, device.getCreatedAt());
        assertEquals(now, device.getLastVerifiedAt());
        assertEquals(2, device.getBackupCodeHashes().size());
        assertTrue(device.isEnabled());
    }
}
