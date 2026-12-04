package id.osprey.iamservice.adapter.rest.dto;

/**
 * Response for MFA enrollment. Contains the TOTP secret, provisioning URI,
 * and single-use backup codes. Backup codes are shown only once at enrollment.
 */
public record MfaEnrollResponse(
        String secretKey,
        String provisioningUri,
        String[] backupCodes
) {
    public MfaEnrollResponse {
        backupCodes = backupCodes == null ? new String[0] : backupCodes.clone();
    }

    @Override
    public String[] backupCodes() {
        return backupCodes.clone();
    }
}
