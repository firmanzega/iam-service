package id.osprey.iamservice.adapter.rest.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * Request to disable MFA. Requires current password confirmation.
 */
public record MfaDisableRequest(
        @NotBlank(message = "Current password is required")
        String currentPassword
) {
}
