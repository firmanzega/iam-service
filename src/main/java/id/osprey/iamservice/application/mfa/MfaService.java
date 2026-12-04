package id.osprey.iamservice.application.mfa;

import id.osprey.iamservice.application.audit.AuditService;
import id.osprey.iamservice.domain.auth.RefreshTokenRepository;
import id.osprey.iamservice.domain.auth.SessionRepository;
import id.osprey.iamservice.domain.mfa.MfaDevice;
import id.osprey.iamservice.domain.mfa.MfaRepository;
import id.osprey.iamservice.domain.security.PasswordEncoder;
import id.osprey.iamservice.domain.shared.DomainException;
import id.osprey.iamservice.domain.user.User;
import id.osprey.iamservice.domain.user.UserRepository;
import id.osprey.iamservice.domain.tenant.TenantContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Set;
import java.util.TreeSet;

/**
 * Use case for TOTP multi-factor authentication (RFC 6238).
 *
 * MFA is optional per user. Enrollment generates a Base32-encoded secret and
 * 8 single-use backup codes (SHA-256 hashed). Activation requires a successful
 * TOTP verification. Login with MFA requires a valid 6-digit code after
 * password validation.
 *
 * TOTP is implemented in-house using HMAC-SHA1 (standard RFC 6238 algorithm)
 * to avoid adding an external dependency.
 */
@Service
public class MfaService {

    private static final int TOTP_CODE_DIGITS = 6;
    private static final long TOTP_TIME_STEP_SECONDS = 30;
    private static final int TOTP_LOOKAHEAD_STEPS = 1; // accept current ±1 step

    private final MfaRepository mfaRepository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final SessionRepository sessionRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final AuditService auditService;
    private final SecureRandom secureRandom = new SecureRandom();

    public MfaService(MfaRepository mfaRepository,
                      UserRepository userRepository,
                      PasswordEncoder passwordEncoder,
                      SessionRepository sessionRepository,
                      RefreshTokenRepository refreshTokenRepository,
                      AuditService auditService) {
        this.mfaRepository = mfaRepository;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.sessionRepository = sessionRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.auditService = auditService;
    }

    /**
     * Starts MFA enrollment for the current user. Generates a secret and backup
     * code hashes, saves the device in disabled state, and returns the
     * provisioning URI plus backup codes (shown once).
     *
     * @param userId   owning user
     * @param tenantId owning tenant
     * @return enrollment data (secret, provisioning URI, backup codes)
     * @throws DomainException if MFA is already enrolled for this user
     */
    @Transactional
    public EnrollmentData startEnrollment(Long userId, Long tenantId) {
        requireTenantContext(tenantId);

        User user = userRepository.findById(userId, tenantId)
                .orElseThrow(() -> new DomainException(
                        DomainException.Reason.USER_NOT_FOUND, "User not found"));

        if (mfaRepository.findByUserId(userId).isPresent()) {
            throw new DomainException(
                    DomainException.Reason.CONFLICT,
                    "MFA is already enrolled for this user");
        }

        String secretKey = generateSecretKey();
        // Generate plain backup codes to show the caller exactly once, while
        // storing only their SHA-256 hashes. The plain codes cannot be
        // recovered from a hash, so both are produced in the same step.
        BackupCodes backupCodes = generateBackupCodes();

        MfaDevice device = new MfaDevice(userId, tenantId, secretKey, backupCodes.hashes());
        mfaRepository.save(device);

        return new EnrollmentData(
                secretKey,
                buildProvisioningUri(user.getUsername(), secretKey),
                backupCodes.copiedPlain());
    }

    /**
     * Completes enrollment by verifying a TOTP code. On success, activates the
     * MFA device.
     *
     * @param userId   owning user
     * @param tenantId owning tenant
     * @param code     6-digit TOTP code
     * @throws DomainException if code is invalid or MFA not enrolled
     */
    @Transactional
    public void completeEnrollment(Long userId, Long tenantId, String code) {
        requireTenantContext(tenantId);

        MfaDevice device = findDeviceOrThrow(userId, tenantId);
        if (device.isEnabled()) {
            throw new DomainException(
                    DomainException.Reason.CONFLICT,
                    "MFA is already enabled for this user");
        }

        if (!verifyTotpCode(device.getSecretKey(), code)) {
            throw new DomainException(
                    DomainException.Reason.INVALID_CREDENTIALS,
                    "Invalid TOTP code");
        }

        device.enable();
        device.setLastVerifiedAt(Instant.now());
        mfaRepository.save(device);
    }

    /**
     * Verifies a TOTP code during a login challenge. The device must be
     * enabled. Returns true on success, false otherwise.
     *
     * @param userId   owning user
     * @param tenantId owning tenant
     * @param code     6-digit TOTP code
     * @return true if code is valid
     * @throws DomainException if MFA not enrolled
     */
    @Transactional(readOnly = true)
    public boolean verifyLoginCode(Long userId, Long tenantId, String code) {
        requireTenantContext(tenantId);

        MfaDevice device = findDeviceOrThrow(userId, tenantId);
        if (!device.isEnabled()) {
            throw new DomainException(
                    DomainException.Reason.FORBIDDEN_ACTION,
                    "MFA is not enabled for this user");
        }

        boolean valid = verifyTotpCode(device.getSecretKey(), code);
        if (valid) {
            device.setLastVerifiedAt(Instant.now());
            mfaRepository.save(device);
        }
        return valid;
    }

    /**
     * Disables MFA for the caller's own account. Requires current password
     * confirmation.
     *
     * @param userId   owning user
     * @param tenantId owning tenant
     * @param currentPassword current password for confirmation
     * @throws DomainException if password is wrong or MFA not enabled
     */
    @Transactional
    public void disableOwnMfa(Long userId, Long tenantId, String currentPassword) {
        requireTenantContext(tenantId);

        User user = userRepository.findById(userId, tenantId)
                .orElseThrow(() -> new DomainException(
                        DomainException.Reason.USER_NOT_FOUND, "User not found"));

        if (!passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
            throw new DomainException(
                    DomainException.Reason.INVALID_CREDENTIALS,
                    "Current password is incorrect");
        }

        MfaDevice device = findDeviceOrThrow(userId, tenantId);
        if (!device.isEnabled()) {
            throw new DomainException(
                    DomainException.Reason.FORBIDDEN_ACTION,
                    "MFA is not enabled for this user");
        }

        mfaRepository.deleteByUserId(userId);
    }

    /**
     * Disables MFA for another user (ADMIN only). Requires current tenant
     * context and target user in the same tenant. Revokes all sessions and
     * refresh tokens of the target user, then records audit action
     * {@code MFA_DISABLED_BY_ADMIN}.
     *
     * @param targetUserId user to disable MFA for
     * @param tenantId     caller's tenant (must match target's tenant)
     * @param actorUserId  administrator who performed the disable
     * @throws DomainException with {@link Reason#USER_NOT_FOUND} (HTTP 404) if
     *                         the target user does not exist, or with
     *                         {@link Reason#FORBIDDEN_ACTION} (HTTP 403) if MFA
     *                         is not enabled or the target is in another tenant
     */
    @Transactional
    public void disableMfaForUser(Long targetUserId, Long tenantId, Long actorUserId) {
        requireTenantContext(tenantId);

        // Target user must exist first. This distinguishes "user not found"
        // (HTTP 404) from "user exists but MFA not enabled" (HTTP 403).
        userRepository.findById(targetUserId, tenantId)
                .orElseThrow(() -> new DomainException(
                        DomainException.Reason.USER_NOT_FOUND,
                        "User not found"));

        MfaDevice device = mfaRepository.findByUserId(targetUserId)
                .orElseThrow(() -> new DomainException(
                        DomainException.Reason.FORBIDDEN_ACTION,
                        "MFA is not enabled for this user"));

        if (!tenantId.equals(device.getTenantId())) {
            throw new DomainException(
                    DomainException.Reason.FORBIDDEN_ACTION,
                    "Target user is not in this tenant");
        }

        mfaRepository.deleteByUserId(targetUserId);

        // Revoke all sessions and refresh tokens of the target user so they
        // must log in again with MFA re-enrolled if desired.
        Instant now = Instant.now();
        sessionRepository.revokeAllForUser(targetUserId, tenantId, now);
        refreshTokenRepository.revokeAllForUser(targetUserId, tenantId, now);

        auditService.record(actorUserId, "MFA_DISABLED_BY_ADMIN", targetUserId,
                "MFA disabled by administrator (user " + actorUserId + ")");
    }

    /**
     * Checks whether MFA is enabled for a user.
     *
     * @param userId   owning user
     * @param tenantId owning tenant
     * @return true if MFA is enabled
     */
    @Transactional(readOnly = true)
    public boolean isMfaEnabled(Long userId, Long tenantId) {
        requireTenantContext(tenantId);
        return mfaRepository.findByUserId(userId)
                .map(MfaDevice::isEnabled)
                .orElse(false);
    }

    /**
     * Returns the number of remaining (unused) backup codes for a user.
     *
     * @param userId   owning user
     * @param tenantId owning tenant
     * @return remaining backup code count
     * @throws DomainException if MFA not enrolled
     */
    @Transactional(readOnly = true)
    public int getRemainingBackupCodes(Long userId, Long tenantId) {
        requireTenantContext(tenantId);
        MfaDevice device = findDeviceOrThrow(userId, tenantId);
        return device.getRemainingBackupCodes();
    }

    /**
     * Verifies a backup code (single-use). Consumes the code on success.
     *
     * @param userId         owning user
     * @param tenantId       owning tenant
     * @param backupCodeHash SHA-256 hash of the backup code
     * @return true if code was valid and consumed
     * @throws DomainException if code is invalid or already used
     */
    @Transactional
    public boolean verifyBackupCode(Long userId, Long tenantId, String backupCodeHash) {
        requireTenantContext(tenantId);

        MfaDevice device = findDeviceOrThrow(userId, tenantId);
        if (!device.isEnabled()) {
            throw new DomainException(
                    DomainException.Reason.FORBIDDEN_ACTION,
                    "MFA is not enabled for this user");
        }

        if (!device.hasBackupCode(backupCodeHash)) {
            throw new DomainException(
                    DomainException.Reason.INVALID_CREDENTIALS,
                    "Backup code is invalid or already used");
        }

        device.consumeBackupCode(backupCodeHash);
        mfaRepository.save(device);
        return true;
    }

    /* ---------------------------------------------------------------- */

    private MfaDevice findDeviceOrThrow(Long userId, Long tenantId) {
        return mfaRepository.findByUserId(userId)
                .filter(device -> tenantId.equals(device.getTenantId()))
                .orElseThrow(() -> new DomainException(
                        DomainException.Reason.FORBIDDEN_ACTION,
                        "MFA is not enrolled for this user"));
    }

    private void requireTenantContext(Long expected) {
        Long current = TenantContext.getTenantId();
        if (current == null || !current.equals(expected)) {
            throw new IllegalStateException(
                    "TenantContext mismatch: expected " + expected
                            + ", current " + current);
        }
    }

    private String generateSecretKey() {
        byte[] random = new byte[20]; // 160 bits -> base32 gives 32 chars
        secureRandom.nextBytes(random);
        return base32Encode(random);
    }

    /**
     * Generates single-use backup codes in one pass so the caller can be shown
     * the plain codes while the database stores only SHA-256 hashes.
     */
    private BackupCodes generateBackupCodes() {
        Set<String> hashes = new TreeSet<>();
        String[] plain = new String[MfaDevice.BACKUP_CODE_COUNT];
        for (int i = 0; i < MfaDevice.BACKUP_CODE_COUNT; i++) {
            byte[] random = new byte[16];
            secureRandom.nextBytes(random);
            String code = base32Encode(random).substring(0, MfaDevice.BACKUP_CODE_LENGTH);
            plain[i] = code;
            hashes.add(sha256Hex(code));
        }
        return new BackupCodes(plain, hashes);
    }

    /** Plain backup codes (shown once) and their stored hashes. */
    private record BackupCodes(String[] plain, Set<String> hashes) {
        private BackupCodes {
            plain = plain == null ? new String[0] : plain.clone();
        }

        private String[] copiedPlain() {
            return plain.clone();
        }
    }

    private static String buildProvisioningUri(String username, String secretKey) {
        return "otpauth://totp/IAM:%s?secret=%s&issuer=IAM"
                .formatted(username, secretKey);
    }

    /* ---------------------------------------------------------------- */
    // TOTP (RFC 6238) implementation using HMAC-SHA1
    /* ---------------------------------------------------------------- */

    private boolean verifyTotpCode(String secretKeyBase32, String code) {
        if (code == null || !code.matches("\\d{" + TOTP_CODE_DIGITS + "}")) {
            return false;
        }

        byte[] secret = base32Decode(secretKeyBase32);
        long now = Instant.now().getEpochSecond();
        long timeStep = now / TOTP_TIME_STEP_SECONDS;

        // Accept current step and +/- lookahead to tolerate clock skew
        for (int i = -TOTP_LOOKAHEAD_STEPS; i <= TOTP_LOOKAHEAD_STEPS; i++) {
            long expected = generateTotp(secret, timeStep + i);
            if (constantTimeEquals(String.format("%06d", expected), code)) {
                return true;
            }
        }
        return false;
    }

    private static long generateTotp(byte[] secret, long timeStep) {
        byte[] timeBytes = new byte[8];
        for (int i = 7; i >= 0; i--) {
            timeBytes[i] = (byte) (timeStep & 0xFF);
            timeStep >>= 8;
        }

        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(secret, "HmacSHA1"));
            byte[] hash = mac.doFinal(timeBytes);

            int offset = hash[hash.length - 1] & 0x0F;
            int binary =
                    ((hash[offset] & 0x7F) << 24)
                            | ((hash[offset + 1] & 0xFF) << 16)
                            | ((hash[offset + 2] & 0xFF) << 8)
                            | (hash[offset + 3] & 0xFF);

            int otp = binary % (int) Math.pow(10, TOTP_CODE_DIGITS);
            return otp;
        } catch (Exception e) {
            throw new IllegalStateException("TOTP computation failed", e);
        }
    }

    private static boolean constantTimeEquals(String a, String b) {
        if (a.length() != b.length()) {
            return false;
        }
        int result = 0;
        for (int i = 0; i < a.length(); i++) {
            result |= a.charAt(i) ^ b.charAt(i);
        }
        return result == 0;
    }

    /* ---------------------------------------------------------------- */
    // Base32 encode/decode (RFC 4648) for TOTP secret
    /* ---------------------------------------------------------------- */

    private static final char[] BASE32_CHARS =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".toCharArray();

    private static String base32Encode(byte[] data) {
        StringBuilder sb = new StringBuilder();
        int bits = 0;
        int value = 0;
        for (byte b : data) {
            value = (value << 8) | (b & 0xFF);
            bits += 8;
            while (bits >= 5) {
                sb.append(BASE32_CHARS[(value >>> (bits - 5)) & 0x1F]);
                bits -= 5;
            }
        }
        if (bits > 0) {
            sb.append(BASE32_CHARS[(value << (5 - bits)) & 0x1F]);
        }
        return sb.toString();
    }

    private static byte[] base32Decode(String base32) {
        base32 = base32.toUpperCase();
        int bits = 0;
        int value = 0;
        java.util.List<byte[]> out = new java.util.ArrayList<>();
        for (int i = 0; i < base32.length(); i++) {
            char c = base32.charAt(i);
            int digit = indexOf(c);
            if (digit < 0) {
                throw new IllegalArgumentException("Invalid base32 character: " + c);
            }
            value = (value << 5) | digit;
            bits += 5;
            if (bits >= 8) {
                out.add(new byte[]{(byte) (value >> (bits - 8))});
                bits -= 8;
            }
        }
        byte[] result = new byte[out.size()];
        for (int i = 0; i < out.size(); i++) {
            result[i] = out.get(i)[0];
        }
        return result;
    }

    private static int indexOf(char c) {
        for (int i = 0; i < BASE32_CHARS.length; i++) {
            if (BASE32_CHARS[i] == c) {
                return i;
            }
        }
        return -1;
    }

    private static String sha256Hex(String input) {
        try {
            java.security.MessageDigest digest =
                    java.security.MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(hash);
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    /**
     * Enrollment result returned once. Backup codes are plain text here and
     * must be shown to the user immediately; they are stored hashed only.
     */
    public record EnrollmentData(String secretKey, String provisioningUri,
                                 String[] backupCodes) {
        public EnrollmentData {
            backupCodes = backupCodes == null ? new String[0] : backupCodes.clone();
        }

        @Override
        public String[] backupCodes() {
            return backupCodes.clone();
        }
    }
}
