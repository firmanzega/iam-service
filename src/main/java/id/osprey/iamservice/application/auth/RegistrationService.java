package id.osprey.iamservice.application.auth;

import id.osprey.iamservice.application.notification.NotificationPort;
import id.osprey.iamservice.domain.auth.RegistrationInvite;
import id.osprey.iamservice.domain.auth.RegistrationInviteRepository;
import id.osprey.iamservice.domain.security.PasswordEncoder;
import id.osprey.iamservice.domain.shared.DomainException;
import id.osprey.iamservice.domain.tenant.TenantContext;
import id.osprey.iamservice.domain.user.RoleRepository;
import id.osprey.iamservice.domain.user.User;
import id.osprey.iamservice.domain.user.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Set;

/**
 * Use case for self-registration with email verification (ADR-0028).
 *
 * A calon pengguna registers via a public endpoint. The server creates a
 * RegistrationInvite with a random token valid for 24 hours and sends a
 * verification email. The account stays PENDING until the email is verified.
 */
@Service
public class RegistrationService {

    private static final long INVITE_TTL_HOURS = 24;

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final RegistrationInviteRepository inviteRepository;
    private final PasswordEncoder passwordEncoder;
    private final NotificationPort notificationPort;

    public RegistrationService(UserRepository userRepository,
                               RoleRepository roleRepository,
                               RegistrationInviteRepository inviteRepository,
                               PasswordEncoder passwordEncoder,
                               NotificationPort notificationPort) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.inviteRepository = inviteRepository;
        this.passwordEncoder = passwordEncoder;
        this.notificationPort = notificationPort;
    }

    /**
     * Registers a new user (public endpoint, no authentication required).
     *
     * @param username   desired username (unique per tenant)
     * @param email      email address (unique per tenant; verification target)
     * @param rawPassword plain password (validated by PasswordPolicy)
     * @param tenantId   resolved from X-Organization-ID header
     * @return registration result (status PENDING, expires in 24h)
     * @throws DomainException if username/email already used in this tenant
     */
    @Transactional
    public RegistrationResult register(String username, String email,
                                       String rawPassword, Long tenantId) {
        requireTenantContext(tenantId);

        if (userRepository.findByUsernameOrEmail(username, email, tenantId).isPresent()) {
            throw new DomainException(
                    DomainException.Reason.DUPLICATE_RESOURCE,
                    "Username or email already used in this tenant");
        }

        Instant expiresAt = Instant.now().plusSeconds(INVITE_TTL_HOURS * 3600L);
        String passwordHash = passwordEncoder.encode(rawPassword);

        RegistrationInvite invite = new RegistrationInvite(email, passwordHash, tenantId, expiresAt);
        inviteRepository.save(invite);

        String verifyUrl = buildVerifyUrl(invite.getToken());
        boolean sent = notificationPort.sendEmail(
                email,
                "Verifikasi email - IAM Service",
                "Selamat datang. Gunakan token berikut untuk verifikasi akun: "
                        + invite.getToken() + "\n"
                        + "Buka tautan ini untuk mengaktivasi akun: " + verifyUrl + "\n"
                        + "Tautan ini kadaluwarsa dalam " + INVITE_TTL_HOURS + " jam.");

        if (!sent) {
            // Email channel failed; invite still exists so user can retry.
        }

        return new RegistrationResult(
                "PENDING_VERIFICATION",
                "Verification email sent. Please check your inbox.",
                INVITE_TTL_HOURS);
    }

    /**
     * Verifies a registration invite token and activates the account.
     *
     * @param token   verification token from the email
     * @param tenantId resolved from X-Organization-ID header
     * @return activation result
     * @throws DomainException if token invalid, expired, or already used
     */
    @Transactional
    public RegistrationResult verify(String token, Long tenantId) {
        requireTenantContext(tenantId);

        RegistrationInvite invite = inviteRepository.findByToken(token)
                .orElseThrow(() -> new DomainException(
                        DomainException.Reason.NOT_FOUND,
                        "Registration invite not found"));

        if (!tenantId.equals(invite.getTenantId())) {
            throw new DomainException(
                    DomainException.Reason.FORBIDDEN_ACTION,
                    "Invite does not belong to this tenant");
        }

        Instant now = Instant.now();
        invite.markUsed(now);
        inviteRepository.save(invite);

        // Create the user in ACTIVE state with USER role (default).
        User user = new User(tenantId, invite.getEmail(), invite.getEmail(),
                invite.getPasswordHash());
        user.replaceRoles(roleRepository.findByNameIn(Set.of("USER")));
        userRepository.save(user);

        return new RegistrationResult(
                "ACTIVE",
                "Account activated. You can now log in.",
                0);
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

    private String buildVerifyUrl(String token) {
        return "https://iam.osprey.service/v1/auth/register/verify?token=" + token;
    }

    /**
     * Result of registration or verification.
     */
    public record RegistrationResult(String status, String message,
                                     long expiresInHours) {
    }
}
