package id.osprey.iamservice.adapter.rest;

import id.osprey.iamservice.adapter.rest.dto.RegisterRequest;
import id.osprey.iamservice.adapter.rest.dto.RegisterResponse;
import id.osprey.iamservice.application.auth.RegistrationService;
import id.osprey.iamservice.domain.tenant.TenantContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for public self-registration with email verification (ADR-0028).
 *
 * Registration does not require authentication. X-Organization-ID header is
 * required to scope the new user to a tenant.
 */
@Tag(name = "Self-registration", description = "Public user self-registration with email verification")
@RestController
@RequestMapping("/v1/auth/register")
public class RegistrationController {

    private final RegistrationService registrationService;

    public RegistrationController(RegistrationService registrationService) {
        this.registrationService = registrationService;
    }

    /**
     * Registers a new user. Creates a RegistrationInvite valid for 24 hours
     * and sends a verification email. The account stays PENDING until verified.
     */
    @Operation(summary = "Self-register with email verification",
            description = "Creates a pending account and sends a verification email.")
    @ApiResponses({
            @ApiResponse(responseCode = "202", description = "Registration accepted"),
            @ApiResponse(responseCode = "400", description = "Invalid request body or password policy violation"),
            @ApiResponse(responseCode = "401", description = "Missing or unknown X-Organization-ID header"),
            @ApiResponse(responseCode = "409", description = "Username or email already used in this tenant"),
            @ApiResponse(responseCode = "429", description = "Too many requests (rate limit exceeded)")
    })
    @PostMapping
    public ResponseEntity<RegisterResponse> register(@Valid RegisterRequest request) {
        Long tenantId = TenantContext.getTenantId();
        RegistrationService.RegistrationResult result =
                registrationService.register(
                        request.username(), request.email(), request.password(), tenantId);
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(new RegisterResponse(result.status(), result.message(), result.expiresInHours()));
    }

    /**
     * Verifies a registration invite token and activates the account.
     * Token is single-use and expires after 24 hours.
     */
    @Operation(summary = "Verify registration email token",
            description = "Activates a PENDING account using the verification token from email.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Account activated"),
            @ApiResponse(responseCode = "400", description = "Token invalid, expired, or already used"),
            @ApiResponse(responseCode = "401", description = "Missing or unknown X-Organization-ID header"),
            @ApiResponse(responseCode = "404", description = "Invite not found")
    })
    @GetMapping("/verify")
    public ResponseEntity<RegisterResponse> verify(
            @Parameter(description = "Registration verification token from the email")
            @RequestParam String token) {
        Long tenantId = TenantContext.getTenantId();
        try {
            RegistrationService.RegistrationResult result =
                    registrationService.verify(token, tenantId);
            return ResponseEntity.ok(
                    new RegisterResponse(result.status(), result.message(), result.expiresInHours()));
        } catch (Exception ex) {
            // Re-throw as DomainException for GlobalExceptionHandler mapping
            throw ex;
        }
    }
}
