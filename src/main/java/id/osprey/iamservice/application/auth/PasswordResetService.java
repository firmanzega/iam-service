package id.osprey.iamservice.application.auth;

import id.osprey.iamservice.application.notification.NotificationPort;
import id.osprey.iamservice.domain.auth.PasswordResetToken;
import id.osprey.iamservice.domain.auth.PasswordResetTokenRepository;
import id.osprey.iamservice.domain.security.PasswordEncoder;
import id.osprey.iamservice.domain.shared.DomainException;
import id.osprey.iamservice.domain.tenant.TenantContext;
import id.osprey.iamservice.domain.auth.TokenRevocationService;
import id.osprey.iamservice.domain.user.User;
import id.osprey.iamservice.domain.user.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Use case for forgot-password / email reset (ADR-0029).
 *
 * A user who forgot their password can request a reset via a public endpoint.
 * The server creates a PasswordResetToken valid for 1 hour and sends a reset
 * email. The response is identical whether the email exists or not, to
 * prevent email enumeration.
 *
 * On successful reset, the password hash is updated, failed-login history is
 * cleared, and ALL sessions + refresh tokens of the user are revoked.
 */
@Service
public class PasswordResetService {

    private static final long TOKEN_TTL_HOURS = 1;

    private final UserRepository userRepository;
    private final PasswordResetTokenRepository tokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final TokenRevocationService revocationService;
    private final NotificationPort notificationPort;

    public PasswordResetService(UserRepository userRepository,
                                PasswordResetTokenRepository tokenRepository,
                                PasswordEncoder passwordEncoder,
                                TokenRevocationService revocationService,
                                NotificationPort notificationPort) {
        this.userRepository = userRepository;
        this.tokenRepository = tokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.revocationService = revocationService;
        this.notificationPort = notificationPort;
    }

    /**
     * Requests a password reset (public endpoint, no authentication required).
     *
     * @param email     email address (may or may not exist)
     * @param tenantId  resolved from X-Organization-ID header
     * @return result with generic message (always the same, to prevent enumeration)
     */
    @Transactional
    public ForgotPasswordResult forgotPassword(String email, Long tenantId) {
        requireTenantContext(tenantId);

        // Always return the same response regardless of whether the email
        // exists, to prevent email enumeration.
        userRepository.findByUsernameOrEmail(email, email, tenantId)
                .ifPresent(user -> {
                    Instant expiresAt = Instant.now().plusSeconds(TOKEN_TTL_HOURS * 3600L);
                    PasswordResetToken token = new PasswordResetToken(
                            user.getId(), user.getTenantId(), expiresAt);
                    tokenRepository.save(token);

                    String resetUrl = buildResetUrl(token.getToken());
                    notificationPort.sendEmail(
                            email,
                            "Reset kata sandi - IAM Service",
                            "Anda meminta reset kata sandi. Gunakan token berikut: "
                                    + token.getToken() + "\n"
                                    + "Buka tautan ini untuk reset kata sandi: " + resetUrl + "\n"
                                    + "Tautan ini kadaluwarsa dalam " + TOKEN_TTL_HOURS + " jam.");
                });

        return new ForgotPasswordResult(
                "RESET_TOKEN_SENT",
                "If an account with this email exists, a reset link has been sent.");
    }

    /**
     * Resets password using a time-limited token (public endpoint).
     *
     * @param token       reset token from the email
     * @param newPassword new password (validated by PasswordPolicy)
     * @param tenantId    resolved from X-Organization-ID header
     * @throws DomainException if token invalid, expired, already used, or password fails policy
     */
    @Transactional
    public void resetPassword(String token, String newPassword, Long tenantId) {
        requireTenantContext(tenantId);

        PasswordResetToken stored = tokenRepository.findByToken(token)
                .orElseThrow(() -> new DomainException(
                        DomainException.Reason.NOT_FOUND,
                        "Password reset token not found"));

        if (!tenantId.equals(stored.getTenantId())) {
            throw new DomainException(
                    DomainException.Reason.FORBIDDEN_ACTION,
                    "Token does not belong to this tenant");
        }

        Instant now = Instant.now();
        stored.markUsed(now);
        tokenRepository.save(stored);

        User user = userRepository.findById(stored.getUserId(), tenantId)
                .orElseThrow(() -> new DomainException(
                        DomainException.Reason.NOT_FOUND,
                        "User not found"));

        String hash = passwordEncoder.encode(newPassword);
        user.changePassword(hash);
        user.clearFailedLogins();
        userRepository.save(user);

        // Revoke all sessions and refresh tokens so stolen tokens cannot be used.
        revocationService.revokeAllTokens(user.getId());
    }

    /* ---------------------------------------------------------------- */

    private void requireTenantContext(Long expected) {
        Long current = TenantContext.getTenantId();
        if (current == null || !current.equals(expected)) {
            throw new IllegalStateException(
                    "TenantContext mismatch: expected " + expected
                            + ", current " + current);
        }
    }

    private String buildResetUrl(String token) {
        return "https://iam.osprey.service/v1/auth/reset-password?token=" + token;
    }

    /**
     * Result of forgot-password request.
     */
    public record ForgotPasswordResult(String status, String message) {
    }
}
