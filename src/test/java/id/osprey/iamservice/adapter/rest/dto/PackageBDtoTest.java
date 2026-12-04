package id.osprey.iamservice.adapter.rest.dto;

import id.osprey.iamservice.application.auth.PasswordResetService;
import id.osprey.iamservice.application.auth.RegistrationService;
import id.osprey.iamservice.application.mfa.MfaService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PackageBDtoTest {

    @Test
    void mfaDtos_exposeValues() {
        MfaEnrollResponse enroll = new MfaEnrollResponse("secret", "otpauth://uri", new String[]{"c1"});
        assertEquals("secret", enroll.secretKey());
        assertEquals("otpauth://uri", enroll.provisioningUri());
        assertEquals(1, enroll.backupCodes().length);

        MfaVerifyRequest verify = new MfaVerifyRequest("123456", null);
        assertEquals("123456", verify.code());
        assertEquals(null, verify.challengeToken());

        MfaVerifyResponse verifyResponse = new MfaVerifyResponse(true, true, "access", "refresh");
        assertTrue(verifyResponse.verified());
        assertTrue(verifyResponse.mfaActivated());
        assertEquals("access", verifyResponse.accessToken());

        MfaDisableRequest disable = new MfaDisableRequest("Password1");
        assertEquals("Password1", disable.currentPassword());

        MfaBackupCodeResponse codes = new MfaBackupCodeResponse(8, 5, 3);
        assertEquals(8, codes.total());
        assertEquals(5, codes.remaining());
        assertEquals(3, codes.used());
    }

    @Test
    void registrationDtos_exposeValues() {
        RegisterRequest request = new RegisterRequest("alice", "alice@example.com", "Password1");
        assertEquals("alice", request.username());
        assertEquals("alice@example.com", request.email());

        RegisterResponse response = new RegisterResponse("PENDING_VERIFICATION", "sent", 24);
        assertEquals("PENDING_VERIFICATION", response.status());
        assertEquals(24, response.expiresInHours());
    }

    @Test
    void passwordResetDtos_exposeValues() {
        ForgotPasswordRequest request = new ForgotPasswordRequest("a@b.com", "org-default");
        assertEquals("a@b.com", request.email());
        assertEquals("org-default", request.organizationId());

        ForgotPasswordResponse response = new ForgotPasswordResponse("RESET_TOKEN_SENT", "message");
        assertEquals("RESET_TOKEN_SENT", response.status());

        ResetPasswordWithTokenRequest reset = new ResetPasswordWithTokenRequest("token", "NewPassword1");
        assertEquals("token", reset.token());
        assertEquals("NewPassword1", reset.newPassword());
    }

    @Test
    void tokenRevokeResponse_exposesValue() {
        TokenRevokeResponse response = new TokenRevokeResponse(true);
        assertTrue(response.revoked());
    }

    @Test
    void serviceResultRecords_exposeValuesAndEquality() {
        MfaService.EnrollmentData enrollment = new MfaService.EnrollmentData(
                "secret", "uri", new String[]{"c1"});
        assertEquals("secret", enrollment.secretKey());

        RegistrationService.RegistrationResult registration =
                new RegistrationService.RegistrationResult("ACTIVE", "ok", 0);
        assertEquals("ACTIVE", registration.status());
        assertEquals(registration, new RegistrationService.RegistrationResult("ACTIVE", "ok", 0));
        assertNotEquals(registration, new RegistrationService.RegistrationResult("PENDING", "ok", 24));

        PasswordResetService.ForgotPasswordResult forgot =
                new PasswordResetService.ForgotPasswordResult("RESET_TOKEN_SENT", "message");
        assertEquals("RESET_TOKEN_SENT", forgot.status());
        assertTrue(forgot.toString().contains("RESET_TOKEN_SENT"));
    }
}
