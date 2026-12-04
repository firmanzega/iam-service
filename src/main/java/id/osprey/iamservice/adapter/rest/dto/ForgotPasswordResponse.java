package id.osprey.iamservice.adapter.rest.dto;

/**
 * Response for forgot-password. Message is generic (identical whether email
 * exists or not) to prevent email enumeration.
 */
public record ForgotPasswordResponse(
        String status,
        String message
) {
}
