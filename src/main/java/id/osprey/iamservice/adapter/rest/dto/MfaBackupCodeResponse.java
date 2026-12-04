package id.osprey.iamservice.adapter.rest.dto;

/**
 * Metadata of backup codes (not the codes themselves, which are shown only
 * once at enrollment).
 */
public record MfaBackupCodeResponse(
        int total,
        int remaining,
        int used
) {
}
