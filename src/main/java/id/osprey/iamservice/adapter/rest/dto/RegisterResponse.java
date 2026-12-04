package id.osprey.iamservice.adapter.rest.dto;

/**
 * Response for self-registration. Status is PENDING_VERIFICATION until the
 * email verification link is opened.
 */
public record RegisterResponse(
        String status,
        String message,
        long expiresInHours
) {
}
