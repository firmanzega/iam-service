package id.osprey.iamservice.adapter.rest.dto;

import jakarta.validation.constraints.Pattern;

/**
 * Request to verify a TOTP code during enrollment or login challenge.
 */
public record MfaVerifyRequest(
        @Pattern(regexp = "^\\d{6}$", message = "TOTP code must be 6 digits")
        String code,
        String challengeToken
) {
}
