package id.osprey.iamservice.infrastructure.persistence;

import id.osprey.iamservice.domain.auth.PasswordResetToken;
import id.osprey.iamservice.domain.auth.RegistrationInvite;
import id.osprey.iamservice.domain.auth.RevokedAccessToken;
import id.osprey.iamservice.domain.mfa.MfaDevice;
import id.osprey.iamservice.domain.tenant.TenantContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PackageBAdapterTest {

    @BeforeEach
    void setUp() {
        TenantContext.setTenantId(1L);
    }

    @Test
    void mfaAdapter_saveNew_andFindByUser() {
        SpringDataMfaRepository repo = mock(SpringDataMfaRepository.class);
        MfaDevicePersistenceAdapter adapter = new MfaDevicePersistenceAdapter(repo);
        when(repo.save(any(MfaDeviceJpaEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        MfaDevice device = new MfaDevice(2L, 1L, "secret", Set.of("h1"));
        MfaDevice saved = adapter.save(device);
        assertEquals("secret", saved.getSecretKey());

        MfaDeviceJpaEntity entity = new MfaDeviceJpaEntity(
                10L, 2L, 1L, "secret", false, Instant.now(), null, Set.of("h1"));
        when(repo.findByUserIdAndTenantId(2L, 1L)).thenReturn(Optional.of(entity));
        assertTrue(adapter.findByUserId(2L).isPresent());
        adapter.deleteByUserId(2L);
        verify(repo).deleteByUserIdAndTenantId(2L, 1L);
    }

    @Test
    void registrationInviteAdapter_saveNew_andFindByToken() {
        SpringDataRegistrationInviteRepository repo = mock(SpringDataRegistrationInviteRepository.class);
        RegistrationInvitePersistenceAdapter adapter = new RegistrationInvitePersistenceAdapter(repo);
        when(repo.save(any(RegistrationInviteJpaEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        RegistrationInvite invite = new RegistrationInvite(
                "a@b.com", "hash", 1L, Instant.now().plusSeconds(3600));
        RegistrationInvite saved = adapter.save(invite);
        assertEquals("a@b.com", saved.getEmail());

        RegistrationInviteJpaEntity entity = new RegistrationInviteJpaEntity(
                1L, "token", "a@b.com", "hash", 1L, Instant.now(), null);
        when(repo.findByTokenAndTenantId("token", 1L)).thenReturn(Optional.of(entity));
        assertTrue(adapter.findByToken("token").isPresent());

        adapter.deleteExpired(Instant.now());
        verify(repo).deleteByTenantIdAndExpiresAtBefore(
                org.mockito.ArgumentMatchers.eq(1L), any(Instant.class));
    }

    @Test
    void passwordResetTokenAdapter_saveNew_andFindByToken() {
        SpringDataPasswordResetTokenRepository repo = mock(SpringDataPasswordResetTokenRepository.class);
        PasswordResetTokenPersistenceAdapter adapter = new PasswordResetTokenPersistenceAdapter(repo);
        when(repo.save(any(PasswordResetTokenJpaEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        PasswordResetToken token = new PasswordResetToken(2L, 1L, Instant.now().plusSeconds(3600));
        PasswordResetToken saved = adapter.save(token);
        assertEquals(2L, saved.getUserId());

        PasswordResetTokenJpaEntity entity = new PasswordResetTokenJpaEntity(
                1L, "token", 2L, 1L, Instant.now(), null);
        when(repo.findByTokenAndTenantId("token", 1L)).thenReturn(Optional.of(entity));
        assertTrue(adapter.findByToken("token").isPresent());

        adapter.deleteExpired(Instant.now());
        verify(repo).deleteByTenantIdAndExpiresAtBefore(
                org.mockito.ArgumentMatchers.eq(1L), any(Instant.class));
    }

    @Test
    void revokedAccessTokenAdapter_saveAndFind_andRevokeAllForUser() {
        SpringDataRevokedAccessTokenRepository repo = mock(SpringDataRevokedAccessTokenRepository.class);
        RevokedAccessTokenPersistenceAdapter adapter = new RevokedAccessTokenPersistenceAdapter(repo);
        when(repo.save(any(RevokedAccessTokenJpaEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        RevokedAccessToken token = new RevokedAccessToken(
                "jti-1", 2L, 1L, Instant.now().plusSeconds(900), Instant.now());
        RevokedAccessToken saved = adapter.save(token);
        assertEquals("jti-1", saved.getJti());

        RevokedAccessTokenJpaEntity entity = new RevokedAccessTokenJpaEntity(
                "jti-1", 2L, 1L, Instant.now(), Instant.now());
        when(repo.findByJtiAndTenantId("jti-1", 1L)).thenReturn(Optional.of(entity));
        assertTrue(adapter.findByJti("jti-1").isPresent());

        when(repo.findByJtiAndTenantId("all:user:2", 1L)).thenReturn(Optional.empty());
        adapter.revokeAllForUser(2L);
        verify(repo, org.mockito.Mockito.times(2)).save(any(RevokedAccessTokenJpaEntity.class));

        adapter.deleteExpired(Instant.now());
        verify(repo).deleteByTenantIdAndExpiresAtBefore(
                org.mockito.ArgumentMatchers.eq(1L), any(Instant.class));
    }
}
