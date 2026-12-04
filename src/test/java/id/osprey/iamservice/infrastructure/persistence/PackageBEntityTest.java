package id.osprey.iamservice.infrastructure.persistence;

import id.osprey.iamservice.domain.auth.PasswordResetToken;
import id.osprey.iamservice.domain.auth.RegistrationInvite;
import id.osprey.iamservice.domain.auth.RevokedAccessToken;
import id.osprey.iamservice.domain.mfa.MfaDevice;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PackageBEntityTest {

    @Test
    void mfaDeviceJpaEntity_roundTripsToDomain() {
        Instant now = Instant.now();
        MfaDeviceJpaEntity entity = new MfaDeviceJpaEntity(
                1L, 2L, 3L, "secret", true, now, now, Set.of("hash1"));

        assertEquals(1L, entity.getId());
        assertEquals(2L, entity.getUserId());
        assertEquals(3L, entity.getTenantId());
        assertEquals("secret", entity.getSecretKey());
        assertTrue(entity.isEnabled());
        assertEquals(now, entity.getCreatedAt());
        assertEquals(now, entity.getLastVerifiedAt());
        assertTrue(entity.getBackupCodeHashes().contains("hash1"));

        MfaDevice domain = entity.toDomain();
        assertEquals(1L, domain.getId());
        assertTrue(domain.isEnabled());
        assertEquals("secret", domain.getSecretKey());
        assertEquals(1, domain.getRemainingBackupCodes());
    }

    @Test
    void mfaDeviceJpaEntity_applyFromCopiesDomain() {
        MfaDeviceJpaEntity entity = new MfaDeviceJpaEntity();
        MfaDevice domain = new MfaDevice(2L, 3L, "newsecret", Set.of("h1"));
        domain.enable();
        domain.setId(1L);
        domain.setCreatedAt(Instant.now());

        entity.applyFrom(domain);

        assertEquals(2L, entity.getUserId());
        assertEquals("newsecret", entity.getSecretKey());
        assertTrue(entity.isEnabled());
    }

    @Test
    void registrationInviteJpaEntity_roundTripsToDomain() {
        Instant now = Instant.now();
        RegistrationInviteJpaEntity entity = new RegistrationInviteJpaEntity(
                1L, "token", "a@b.com", "hash", 2L, now, now);

        assertEquals(1L, entity.getId());
        assertEquals("token", entity.getToken());
        assertEquals("a@b.com", entity.getEmail());
        assertEquals("hash", entity.getPasswordHash());
        assertEquals(2L, entity.getTenantId());
        assertEquals(now, entity.getExpiresAt());
        assertEquals(now, entity.getUsedAt());

        RegistrationInvite domain = entity.toDomain();
        assertEquals("token", domain.getToken());
        assertTrue(domain.isUsed());
    }

    @Test
    void registrationInviteJpaEntity_applyFromCopiesDomain() {
        RegistrationInviteJpaEntity entity = new RegistrationInviteJpaEntity();
        RegistrationInvite domain = new RegistrationInvite(
                1L, "t2", "c@d.com", "hash2", 2L, Instant.now(), null);
        entity.applyFrom(domain);
        assertEquals("t2", entity.getToken());
        assertEquals("c@d.com", entity.getEmail());
    }

    @Test
    void passwordResetTokenJpaEntity_roundTripsToDomain() {
        Instant now = Instant.now();
        PasswordResetTokenJpaEntity entity = new PasswordResetTokenJpaEntity(
                1L, "token", 2L, 3L, now, now);

        assertEquals(1L, entity.getId());
        assertEquals("token", entity.getToken());
        assertEquals(2L, entity.getUserId());
        assertEquals(3L, entity.getTenantId());
        assertEquals(now, entity.getExpiresAt());
        assertEquals(now, entity.getUsedAt());

        PasswordResetToken domain = entity.toDomain();
        assertEquals("token", domain.getToken());
        assertTrue(domain.isUsed());
    }

    @Test
    void passwordResetTokenJpaEntity_applyFromCopiesDomain() {
        PasswordResetTokenJpaEntity entity = new PasswordResetTokenJpaEntity();
        PasswordResetToken domain = new PasswordResetToken(
                1L, "t2", 2L, 3L, Instant.now(), null);
        entity.applyFrom(domain);
        assertEquals("t2", entity.getToken());
        assertEquals(2L, entity.getUserId());
    }

    @Test
    void revokedAccessTokenJpaEntity_roundTripsToDomain() {
        Instant now = Instant.now();
        RevokedAccessTokenJpaEntity entity = new RevokedAccessTokenJpaEntity(
                "jti-1", 2L, 3L, now, now);

        assertEquals("jti-1", entity.getJti());
        assertEquals(2L, entity.getUserId());
        assertEquals(3L, entity.getTenantId());
        assertEquals(now, entity.getExpiresAt());
        assertEquals(now, entity.getCreatedAt());

        RevokedAccessToken domain = entity.toDomain();
        assertEquals("jti-1", domain.getJti());
        assertEquals(2L, domain.getUserId());
    }

    @Test
    void revokedAccessTokenJpaEntity_applyFromCopiesDomain() {
        RevokedAccessTokenJpaEntity entity = new RevokedAccessTokenJpaEntity(
                "jti-2", null, null, null, null);
        RevokedAccessToken domain = new RevokedAccessToken(
                "jti-2", 2L, 3L, Instant.now(), Instant.now());
        entity.applyFrom(domain);
        assertEquals("jti-2", entity.getJti());
        assertEquals(2L, entity.getUserId());
        assertEquals(3L, entity.getTenantId());
    }

    @Test
    void mfaDeviceJpaEntity_settersCoverAllFields() {
        MfaDeviceJpaEntity e = new MfaDeviceJpaEntity();
        Instant now = Instant.now();
        e.setId(1L);
        e.setUserId(2L);
        e.setTenantId(3L);
        e.setSecretKey("secret");
        e.setEnabled(true);
        e.setCreatedAt(now);
        e.setLastVerifiedAt(now);
        e.setBackupCodeHashes(Set.of("h1"));
        assertEquals(1L, e.getId());
        assertEquals(2L, e.getUserId());
        assertEquals(3L, e.getTenantId());
        assertEquals("secret", e.getSecretKey());
        assertTrue(e.isEnabled());
        assertEquals(now, e.getCreatedAt());
        assertEquals(now, e.getLastVerifiedAt());
        assertTrue(e.getBackupCodeHashes().contains("h1"));
    }

    @Test
    void registrationInviteJpaEntity_settersCoverAllFields() {
        RegistrationInviteJpaEntity e = new RegistrationInviteJpaEntity();
        Instant now = Instant.now();
        e.setId(1L);
        e.setToken("t");
        e.setEmail("a@b.com");
        e.setPasswordHash("hash");
        e.setTenantId(2L);
        e.setExpiresAt(now);
        e.setUsedAt(now);
        assertEquals(1L, e.getId());
        assertEquals("t", e.getToken());
        assertEquals("a@b.com", e.getEmail());
        assertEquals("hash", e.getPasswordHash());
        assertEquals(2L, e.getTenantId());
        assertEquals(now, e.getExpiresAt());
        assertEquals(now, e.getUsedAt());
    }

    @Test
    void passwordResetTokenJpaEntity_settersCoverAllFields() {
        PasswordResetTokenJpaEntity e = new PasswordResetTokenJpaEntity();
        Instant now = Instant.now();
        e.setId(1L);
        e.setToken("t");
        e.setUserId(2L);
        e.setTenantId(3L);
        e.setExpiresAt(now);
        e.setUsedAt(now);
        assertEquals(1L, e.getId());
        assertEquals("t", e.getToken());
        assertEquals(2L, e.getUserId());
        assertEquals(3L, e.getTenantId());
        assertEquals(now, e.getExpiresAt());
        assertEquals(now, e.getUsedAt());
    }

    @Test
    void revokedAccessTokenJpaEntity_settersCoverAllFields() {
        RevokedAccessTokenJpaEntity e = new RevokedAccessTokenJpaEntity();
        Instant now = Instant.now();
        e.setJti("jti");
        e.setUserId(2L);
        e.setTenantId(3L);
        e.setExpiresAt(now);
        e.setCreatedAt(now);
        assertEquals("jti", e.getJti());
        assertEquals(2L, e.getUserId());
        assertEquals(3L, e.getTenantId());
        assertEquals(now, e.getExpiresAt());
        assertEquals(now, e.getCreatedAt());
    }
}
