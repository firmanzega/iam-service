package id.osprey.iamservice.adapter.rest.dto;

/**
 * Response for access token revocation.
 */
public record TokenRevokeResponse(
        boolean revoked
) {
}
