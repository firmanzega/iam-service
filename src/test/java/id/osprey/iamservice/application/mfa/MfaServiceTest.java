package id.osprey.iamservice.application.mfa;

import id.osprey.iamservice.application.audit.AuditService;
import id.osprey.iamservice.domain.auth.RefreshTokenRepository;
import id.osprey.iamservice.domain.auth.SessionRepository;
import id.osprey.iamservice.domain.mfa.MfaDevice;
import id.osprey.iamservice.domain.mfa.MfaRepository;
import id.osprey.iamservice.domain.security.PasswordEncoder;
import id.osprey.iamservice.domain.shared.DomainException;
import id.osprey.iamservice.domain.tenant.TenantContext;
import id.osprey.iamservice.domain.user.User;
import id.osprey.iamservice.domain.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MfaServiceTest {

    private MfaRepository mfaRepository;
    private UserRepository userRepository;
    private PasswordEncoder passwordEncoder;
    private SessionRepository sessionRepository;
    private RefreshTokenRepository refreshTokenRepository;
    private AuditService auditService;
    private MfaService service;

    @BeforeEach
    void setUp() {
        mfaRepository = mock(MfaRepository.class);
        userRepository = mock(UserRepository.class);
        passwordEncoder = mock(PasswordEncoder.class);
        sessionRepository = mock(SessionRepository.class);
        refreshTokenRepository = mock(RefreshTokenRepository.class);
        auditService = mock(AuditService.class);
        service = new MfaService(mfaRepository, userRepository, passwordEncoder,
                sessionRepository, refreshTokenRepository, auditService);
        TenantContext.setTenantId(1L);
    }

    @Test
    void startEnrollment_generatesSecretAndBackupCodes() {
        User user = new User(1L, "alice", "alice@example.com", "hash", true, 0, null, null, null, 0L, Set.of());
        when(userRepository.findById(1L, 1L)).thenReturn(Optional.of(user));
        when(mfaRepository.findByUserId(1L)).thenReturn(Optional.empty());

        MfaService.EnrollmentData data = service.startEnrollment(1L, 1L);

        assertFalse(data.secretKey().isEmpty());
        assertEquals(8, data.backupCodes().length);
        assertTrue(data.provisioningUri().startsWith("otpauth://totp/"));
        verify(mfaRepository).save(any(MfaDevice.class));
    }

    @Test
    void startEnrollment_plainBackupCode_matchesStoredHash() {
        // SEC-PB-002 regression: plain codes shown to the caller must be
        // verifiable against the hashes stored in the device.
        User user = new User(1L, "alice", "alice@example.com", "hash", true, 0, null, null, null, 0L, Set.of());
        when(userRepository.findById(1L, 1L)).thenReturn(Optional.of(user));
        when(mfaRepository.findByUserId(1L)).thenReturn(Optional.empty());
        org.mockito.ArgumentCaptor<MfaDevice> deviceCaptor =
                org.mockito.ArgumentCaptor.forClass(MfaDevice.class);
        when(mfaRepository.save(any(MfaDevice.class))).thenAnswer(inv -> inv.getArgument(0));

        MfaService.EnrollmentData data = service.startEnrollment(1L, 1L);
        verify(mfaRepository).save(deviceCaptor.capture());
        MfaDevice saved = deviceCaptor.getValue();

        String plainCode = data.backupCodes()[0];
        String storedHash = saved.getBackupCodeHashes().iterator().next();
        // Hash the plain code with the same scheme as the service (SHA-256 of
        // UTF-8 bytes) and verify it is among the stored hashes.
        String hashed = sha256HexOf(plainCode);
        assertTrue(saved.hasBackupCode(hashed),
                "plain backup code must hash to a stored hash");
        assertTrue(saved.getBackupCodeHashes().contains(storedHash));
    }

    private static String sha256HexOf(String input) {
        try {
            java.security.MessageDigest digest =
                    java.security.MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.Base64.getEncoder().encodeToString(hash);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void startEnrollment_whenAlreadyEnrolled_throwsConflict() {
        when(mfaRepository.findByUserId(1L)).thenReturn(Optional.of(new MfaDevice(1L, 1L, "secret", Set.of())));
        assertThrows(DomainException.class, () -> service.startEnrollment(1L, 1L));
    }

    @Test
    void completeEnrollment_invalidCode_throwsAndStaysDisabled() {
        MfaDevice device = new MfaDevice(1L, 1L, "AAAAAAAAAAAAAAAAAAAA", Set.of());
        when(mfaRepository.findByUserId(1L)).thenReturn(Optional.of(device));
        when(mfaRepository.save(any(MfaDevice.class))).thenAnswer(inv -> inv.getArgument(0));

        assertThrows(DomainException.class,
                () -> service.completeEnrollment(1L, 1L, "000000"));
        assertFalse(device.isEnabled());
    }

    @Test
    void disableOwnMfa_wrongPassword_throws() {
        User user = new User(1L, "alice", "alice@example.com", "hash", true, 0, null, null, null, 0L, Set.of());
        when(userRepository.findById(1L, 1L)).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("wrong", "hash")).thenReturn(false);
        assertThrows(DomainException.class,
                () -> service.disableOwnMfa(1L, 1L, "wrong"));
    }

    @Test
    void isMfaEnabled_whenNotEnrolled_returnsFalse() {
        when(mfaRepository.findByUserId(1L)).thenReturn(Optional.empty());
        assertFalse(service.isMfaEnabled(1L, 1L));
    }

    @Test
    void isMfaEnabled_whenEnrolledAndEnabled_returnsTrue() {
        MfaDevice device = new MfaDevice(1L, 1L, "secret", Set.of());
        device.enable();
        when(mfaRepository.findByUserId(1L)).thenReturn(Optional.of(device));
        assertTrue(service.isMfaEnabled(1L, 1L));
    }

    @Test
    void getRemainingBackupCodes_returnsCount() {
        MfaDevice device = new MfaDevice(1L, 1L, "secret", Set.of("h1", "h2", "h3"));
        when(mfaRepository.findByUserId(1L)).thenReturn(Optional.of(device));
        assertEquals(3, service.getRemainingBackupCodes(1L, 1L));
    }

    @Test
    void verifyBackupCode_validCode_consumesIt() {
        String hash = "hash1";
        MfaDevice device = new MfaDevice(1L, 1L, "secret", Set.of(hash));
        device.enable();
        when(mfaRepository.findByUserId(1L)).thenReturn(Optional.of(device));
        when(mfaRepository.save(any(MfaDevice.class))).thenAnswer(inv -> inv.getArgument(0));

        assertTrue(service.verifyBackupCode(1L, 1L, hash));
        assertFalse(device.hasBackupCode(hash));
    }

    @Test
    void verifyBackupCode_invalidCode_throws() {
        MfaDevice device = new MfaDevice(1L, 1L, "secret", Set.of("hash1"));
        device.enable();
        when(mfaRepository.findByUserId(1L)).thenReturn(Optional.of(device));
        assertThrows(DomainException.class,
                () -> service.verifyBackupCode(1L, 1L, "wrong"));
    }

    @Test
    void disableMfaForUser_existingDevice_deletesAndRevokes() {
        User target = new User(2L, 1L, "bob", "bob@example.com", "hash", true, 0, null, null, null, 0L, Set.of());
        MfaDevice device = new MfaDevice(2L, 1L, "secret", Set.of());
        device.enable();
        when(userRepository.findById(2L, 1L)).thenReturn(Optional.of(target));
        when(mfaRepository.findByUserId(2L)).thenReturn(Optional.of(device));
        when(sessionRepository.revokeAllForUser(eq(2L), eq(1L), any(Instant.class))).thenReturn(1L);
        when(refreshTokenRepository.revokeAllForUser(eq(2L), eq(1L), any(Instant.class))).thenReturn(1L);

        service.disableMfaForUser(2L, 1L, 99L);

        verify(mfaRepository).deleteByUserId(2L);
        verify(sessionRepository).revokeAllForUser(eq(2L), eq(1L), any(Instant.class));
        verify(refreshTokenRepository).revokeAllForUser(eq(2L), eq(1L), any(Instant.class));
        verify(auditService).record(eq(99L), eq("MFA_DISABLED_BY_ADMIN"), eq(2L),
                eq("MFA disabled by administrator (user 99)"));
    }

    @Test
    void disableMfaForUser_unknownTargetUser_throwsNotFound() {
        when(userRepository.findById(99L, 1L)).thenReturn(Optional.empty());

        assertThrows(DomainException.class,
                () -> service.disableMfaForUser(99L, 1L, 1L));

        verify(mfaRepository, never()).findByUserId(anyLong());
        verify(mfaRepository, never()).deleteByUserId(anyLong());
        verify(sessionRepository, never()).revokeAllForUser(anyLong(), anyLong(), any());
        verify(refreshTokenRepository, never()).revokeAllForUser(anyLong(), anyLong(), any());
        verify(auditService, never()).record(anyLong(), anyString(), anyLong(), anyString());
    }

    @Test
    void completeEnrollment_validCode_activatesDevice() throws Exception {
        String secret = "JBSWY3DPEHPK3PXP";
        MfaDevice device = new MfaDevice(1L, 1L, secret, Set.of());
        when(mfaRepository.findByUserId(1L)).thenReturn(Optional.of(device));
        when(mfaRepository.save(any(MfaDevice.class))).thenAnswer(inv -> inv.getArgument(0));

        String code = computeTotp(secret, Instant.now().getEpochSecond() / 30);
        service.completeEnrollment(1L, 1L, code);
        assertTrue(device.isEnabled());
    }

    @Test
    void verifyLoginCode_validCode_returnsTrue() throws Exception {
        String secret = "JBSWY3DPEHPK3PXP";
        MfaDevice device = new MfaDevice(1L, 1L, secret, Set.of());
        device.enable();
        when(mfaRepository.findByUserId(1L)).thenReturn(Optional.of(device));
        when(mfaRepository.save(any(MfaDevice.class))).thenAnswer(inv -> inv.getArgument(0));

        String code = computeTotp(secret, Instant.now().getEpochSecond() / 30);
        assertTrue(service.verifyLoginCode(1L, 1L, code));
    }

    /** Minimal RFC 6238 TOTP implementation for test vectors. */
    private static String computeTotp(String base32Secret, long timeStep) throws Exception {
        byte[] key = base32Decode(base32Secret);
        byte[] time = new byte[8];
        for (int i = 7; i >= 0; i--) {
            time[i] = (byte) (timeStep & 0xFF);
            timeStep >>= 8;
        }
        Mac mac = Mac.getInstance("HmacSHA1");
        mac.init(new SecretKeySpec(key, "HmacSHA1"));
        byte[] hash = mac.doFinal(time);
        int offset = hash[hash.length - 1] & 0x0F;
        int binary = ((hash[offset] & 0x7F) << 24)
                | ((hash[offset + 1] & 0xFF) << 16)
                | ((hash[offset + 2] & 0xFF) << 8)
                | (hash[offset + 3] & 0xFF);
        return String.format("%06d", binary % 1_000_000);
    }

    private static byte[] base32Decode(String input) {
        String chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
        int bits = 0;
        int value = 0;
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        for (char c : input.toUpperCase().toCharArray()) {
            int digit = chars.indexOf(c);
            if (digit < 0) {
                throw new IllegalArgumentException("bad base32: " + c);
            }
            value = (value << 5) | digit;
            bits += 5;
            if (bits >= 8) {
                out.write((byte) (value >>> (bits - 8)));
                bits -= 8;
            }
        }
        return out.toByteArray();
    }
}
