package id.osprey.iamservice.adapter.rest.dto;

/**
 * Response for TOTP verification. On the login-challenge path, access and
 * refresh tokens are issued after successful verification.
 */
public record MfaVerifyResponse(
        boolean verified,
        boolean mfaActivated,
        String accessToken,
        String refreshToken
) {
}
