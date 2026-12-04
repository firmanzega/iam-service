package id.osprey.iamservice.adapter.rest;

import id.osprey.iamservice.adapter.rest.dto.MfaBackupCodeResponse;
import id.osprey.iamservice.application.auth.AuthService;
import id.osprey.iamservice.domain.auth.MfaChallengeVerifier;
import id.osprey.iamservice.domain.shared.DomainException;
import id.osprey.iamservice.adapter.rest.dto.MfaDisableRequest;
import id.osprey.iamservice.adapter.rest.dto.MfaEnrollResponse;
import id.osprey.iamservice.adapter.rest.dto.MfaVerifyRequest;
import id.osprey.iamservice.adapter.rest.dto.MfaVerifyResponse;
import id.osprey.iamservice.application.mfa.MfaService;
import id.osprey.iamservice.domain.tenant.TenantContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for TOTP multi-factor authentication (ADR-0027).
 *
 * All endpoints require authentication and X-Organization-ID header.
 * MFA is optional per user: enrollment is opt-in, and login requires TOTP
 * only after the user has activated MFA.
 */
@Tag(name = "MFA", description = "Multi-factor authentication (TOTP) enrollment, verification, and disable")
@RestController
@RequestMapping("/v1/auth/mfa")
public class MfaController {

    private final MfaService mfaService;
    private final AuthService authService;
    private final MfaChallengeVerifier challengeVerifier;

    public MfaController(MfaService mfaService, AuthService authService,
                         MfaChallengeVerifier challengeVerifier) {
        this.mfaService = mfaService;
        this.authService = authService;
        this.challengeVerifier = challengeVerifier;
    }

    /**
     * Starts MFA enrollment. Generates a TOTP secret and 8 single-use backup
     * codes. The device is saved in disabled state; activation happens after
     * successful verification via POST /auth/mfa/verify.
     */
    @Operation(summary = "Start TOTP enrollment",
            description = "Returns a provisioning URI (QR code) and backup codes shown once.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Enrollment started"),
            @ApiResponse(responseCode = "400", description = "MFA already enrolled"),
            @ApiResponse(responseCode = "401", description = "Not authenticated"),
            @ApiResponse(responseCode = "403", description = "MFA enrollment not allowed")
    })
    @SecurityRequirement(name = "bearerAuth")
    @PostMapping("/enroll")
    public MfaEnrollResponse enroll(@AuthenticationPrincipal Jwt jwt) {
        Long userId = WebMapper.actorId(jwt);
        Long tenantId = TenantContext.getTenantId();
        MfaService.EnrollmentData data = mfaService.startEnrollment(userId, tenantId);
        return new MfaEnrollResponse(data.secretKey(), data.provisioningUri(), data.backupCodes());
    }

    /**
     * Verifies a 6-digit TOTP code. Two modes:
     * <ul>
     *   <li>Enrollment: activates MFA on the account.</li>
     *   <li>Login challenge: completes login after MFA_REQUIRED, issuing a new
     *       access + refresh token pair.</li>
     * </ul>
     */
    @Operation(summary = "Verify TOTP code",
            description = "Verifies a 6-digit code during enrollment or a login challenge.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Code verified"),
            @ApiResponse(responseCode = "400", description = "Invalid code format"),
            @ApiResponse(responseCode = "401", description = "Invalid TOTP code or not authenticated"),
            @ApiResponse(responseCode = "403", description = "MFA not enrolled")
    })
    @PostMapping("/verify")
    public MfaVerifyResponse verify(@AuthenticationPrincipal Jwt jwt,
                                    @Valid MfaVerifyRequest request) {
        Long tenantId = TenantContext.getTenantId();

        if (request.challengeToken() != null && !request.challengeToken().isBlank()) {
            // Login-challenge path: caller is not authenticated; the signed
            // challenge token proves they passed password validation.
            MfaChallengeVerifier.MfaChallengeClaims claims =
                    challengeVerifier.verify(request.challengeToken());
            var pair = authService.completeMfaLogin(claims, request.code(), tenantId);
            return new MfaVerifyResponse(true, true,
                    pair.accessToken(), pair.refreshToken());
        }

        // Enrollment verification path: caller must be authenticated.
        if (jwt == null) {
            throw new DomainException(
                    DomainException.Reason.INVALID_CREDENTIALS,
                    "Authentication or MFA challenge token is required");
        }
        Long userId = WebMapper.actorId(jwt);
        boolean valid = mfaService.verifyLoginCode(userId, tenantId, request.code());
        boolean enabled = mfaService.isMfaEnabled(userId, tenantId);

        return new MfaVerifyResponse(valid, enabled, null, null);
    }

    /**
     * Disables MFA for the caller's own account. Requires current password.
     */
    @Operation(summary = "Disable own MFA",
            description = "Disables TOTP MFA and removes all backup codes.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "MFA disabled"),
            @ApiResponse(responseCode = "400", description = "Wrong current password"),
            @ApiResponse(responseCode = "401", description = "Not authenticated"),
            @ApiResponse(responseCode = "403", description = "MFA not enabled")
    })
    @SecurityRequirement(name = "bearerAuth")
    @PostMapping("/disable")
    public ResponseEntity<Void> disable(@AuthenticationPrincipal Jwt jwt,
                                        @Valid MfaDisableRequest request) {
        Long userId = WebMapper.actorId(jwt);
        Long tenantId = TenantContext.getTenantId();
        mfaService.disableOwnMfa(userId, tenantId, request.currentPassword());
        return ResponseEntity.status(HttpStatus.NO_CONTENT).build();
    }

    /**
     * Lists backup code metadata (counts only, not the code values).
     */
    @Operation(summary = "List backup code metadata",
            description = "Returns total, remaining, and used backup code counts.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Backup code metadata"),
            @ApiResponse(responseCode = "401", description = "Not authenticated"),
            @ApiResponse(responseCode = "403", description = "MFA not enabled")
    })
    @SecurityRequirement(name = "bearerAuth")
    @GetMapping("/backup-codes")
    public MfaBackupCodeResponse listBackupCodes(@AuthenticationPrincipal Jwt jwt) {
        Long userId = WebMapper.actorId(jwt);
        Long tenantId = TenantContext.getTenantId();
        int remaining = mfaService.getRemainingBackupCodes(userId, tenantId);
        return new MfaBackupCodeResponse(8, remaining, 8 - remaining);
    }
}
