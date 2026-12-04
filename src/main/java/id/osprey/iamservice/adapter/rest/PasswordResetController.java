package id.osprey.iamservice.adapter.rest;

import id.osprey.iamservice.adapter.rest.dto.ForgotPasswordRequest;
import id.osprey.iamservice.adapter.rest.dto.ForgotPasswordResponse;
import id.osprey.iamservice.adapter.rest.dto.ResetPasswordWithTokenRequest;
import id.osprey.iamservice.application.auth.PasswordResetService;
import id.osprey.iamservice.domain.tenant.TenantContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for forgot-password / email-based reset (ADR-0029).
 *
 * Both endpoints are public (no authentication required). X-Organization-ID
 * header is required to scope the lookup to a tenant.
 */
@Tag(name = "Password reset", description = "Public forgot-password and email-based password reset")
@RestController
@RequestMapping("/v1/auth")
public class PasswordResetController {

    private final PasswordResetService passwordResetService;

    public PasswordResetController(PasswordResetService passwordResetService) {
        this.passwordResetService = passwordResetService;
    }

    /**
     * Requests a password reset. Creates a token valid for 1 hour and sends
     * a reset email. The response is identical whether the email exists or
     * not, to prevent email enumeration.
     */
    @Operation(summary = "Request password reset via email",
            description = "Sends a reset link by email. Response is identical whether the email exists or not.")
    @ApiResponses({
            @ApiResponse(responseCode = "202", description = "Reset requested"),
            @ApiResponse(responseCode = "400", description = "Invalid request body"),
            @ApiResponse(responseCode = "401", description = "Missing or unknown X-Organization-ID header"),
            @ApiResponse(responseCode = "429", description = "Too many requests (rate limit exceeded)")
    })
    @PostMapping("/forgot-password")
    public ResponseEntity<ForgotPasswordResponse> forgotPassword(
            @Valid ForgotPasswordRequest request) {
        Long tenantId = TenantContext.getTenantId();
        PasswordResetService.ForgotPasswordResult result =
                passwordResetService.forgotPassword(request.email(), tenantId);
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(new ForgotPasswordResponse(result.status(), result.message()));
    }

    /**
     * Resets password using a time-limited token. On success, all sessions
     * and refresh tokens of the user are revoked.
     */
    @Operation(summary = "Reset password with token",
            description = "Validates the reset token, updates the password, and revokes all sessions.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Password reset"),
            @ApiResponse(responseCode = "400",
                    description = "Token invalid, expired, already used, or password fails policy"),
            @ApiResponse(responseCode = "401", description = "Missing or unknown X-Organization-ID header"),
            @ApiResponse(responseCode = "404", description = "Token not found")
    })
    @PostMapping("/reset-password")
    public ResponseEntity<Void> resetPassword(
            @Valid ResetPasswordWithTokenRequest request) {
        Long tenantId = TenantContext.getTenantId();
        passwordResetService.resetPassword(request.token(), request.newPassword(), tenantId);
        return ResponseEntity.status(HttpStatus.NO_CONTENT).build();
    }
}
