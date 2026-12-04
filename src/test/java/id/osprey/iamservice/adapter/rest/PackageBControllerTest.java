package id.osprey.iamservice.adapter.rest;

import id.osprey.iamservice.adapter.rest.dto.MfaDisableRequest;
import id.osprey.iamservice.adapter.rest.dto.MfaVerifyRequest;
import id.osprey.iamservice.adapter.rest.dto.RegisterRequest;
import id.osprey.iamservice.adapter.rest.dto.ResetPasswordWithTokenRequest;
import id.osprey.iamservice.application.auth.AuthService;
import id.osprey.iamservice.application.auth.PasswordResetService;
import id.osprey.iamservice.application.auth.RegistrationService;
import id.osprey.iamservice.domain.auth.MfaChallengeVerifier;
import id.osprey.iamservice.application.mfa.MfaService;
import id.osprey.iamservice.domain.auth.RevokedAccessTokenRepository;
import id.osprey.iamservice.domain.auth.TokenRevocationService;
import id.osprey.iamservice.domain.tenant.TenantContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PackageBControllerTest {

    private MfaService mfaService;
    private AuthService authService;
    private MfaChallengeVerifier challengeVerifier;
    private RegistrationService registrationService;
    private PasswordResetService passwordResetService;
    private RevokedAccessTokenRepository revocationRepository;
    private TokenRevocationService revocationService;

    @BeforeEach
    void setUp() {
        mfaService = mock(MfaService.class);
        authService = mock(AuthService.class);
        challengeVerifier = mock(MfaChallengeVerifier.class);
        registrationService = mock(RegistrationService.class);
        passwordResetService = mock(PasswordResetService.class);
        revocationRepository = mock(RevokedAccessTokenRepository.class);
        revocationService = mock(TokenRevocationService.class);
        TenantContext.setTenantId(1L);
    }

    private MfaController mfaController() {
        return new MfaController(mfaService, authService, challengeVerifier);
    }

    private Jwt jwt() {
        return Jwt.withTokenValue("token")
                .header("alg", "HS256")
                .subject("42")
                .claim("jti", "jti-1")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(900))
                .build();
    }

    @Test
    void mfaController_enroll_returnsEnrollmentData() {
        when(mfaService.startEnrollment(42L, 1L)).thenReturn(
                new MfaService.EnrollmentData("secret", "otpauth://totp/IAM:alice?secret=secret",
                        new String[]{"c1", "c2"}));
        MfaController controller = mfaController();

        var response = controller.enroll(jwt());
        assertEquals("secret", response.secretKey());
        assertEquals(2, response.backupCodes().length);
    }

    @Test
    void mfaController_verify_returnsResult() {
        when(mfaService.verifyLoginCode(42L, 1L, "123456")).thenReturn(true);
        when(mfaService.isMfaEnabled(42L, 1L)).thenReturn(true);
        MfaController controller = mfaController();

        var response = controller.verify(jwt(), new MfaVerifyRequest("123456", null));
        assertTrue(response.verified());
        assertTrue(response.mfaActivated());
    }

    @Test
    void mfaController_disable_returns204() {
        MfaController controller = mfaController();
        var response = controller.disable(jwt(), new MfaDisableRequest("Password1"));
        assertEquals(HttpStatus.NO_CONTENT, response.getStatusCode());
        verify(mfaService).disableOwnMfa(42L, 1L, "Password1");
    }

    @Test
    void mfaController_listBackupCodes_returnsMetadata() {
        when(mfaService.getRemainingBackupCodes(42L, 1L)).thenReturn(5);
        MfaController controller = mfaController();

        var response = controller.listBackupCodes(jwt());
        assertEquals(8, response.total());
        assertEquals(5, response.remaining());
        assertEquals(3, response.used());
    }

    @Test
    void registrationController_register_returns202() {
        when(registrationService.register(anyString(), anyString(), anyString(), any(Long.class)))
                .thenReturn(new RegistrationService.RegistrationResult(
                        "PENDING_VERIFICATION", "Verification email sent", 24));
        RegistrationController controller = new RegistrationController(registrationService);

        var response = controller.register(
                new RegisterRequest("alice", "alice@example.com", "Password1"));
        assertEquals(HttpStatus.ACCEPTED, response.getStatusCode());
        assertEquals("PENDING_VERIFICATION", response.getBody().status());
    }

    @Test
    void registrationController_verify_returns200() {
        when(registrationService.verify("token", 1L)).thenReturn(
                new RegistrationService.RegistrationResult("ACTIVE", "Account activated", 0));
        RegistrationController controller = new RegistrationController(registrationService);

        var response = controller.verify("token");
        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals("ACTIVE", response.getBody().status());
    }

    @Test
    void passwordResetController_forgotPassword_returns202() {
        when(passwordResetService.forgotPassword(anyString(), any(Long.class))).thenReturn(
                new PasswordResetService.ForgotPasswordResult(
                        "RESET_TOKEN_SENT", "If account exists, a reset link has been sent"));
        PasswordResetController controller = new PasswordResetController(passwordResetService);

        var response = controller.forgotPassword(
                new id.osprey.iamservice.adapter.rest.dto.ForgotPasswordRequest(
                        "alice@example.com", "org-default"));
        assertEquals(HttpStatus.ACCEPTED, response.getStatusCode());
        assertEquals("RESET_TOKEN_SENT", response.getBody().status());
    }

    @Test
    void passwordResetController_resetPassword_returns204() {
        PasswordResetController controller = new PasswordResetController(passwordResetService);
        var response = controller.resetPassword(
                new ResetPasswordWithTokenRequest("token", "NewPassword1"));
        assertEquals(HttpStatus.NO_CONTENT, response.getStatusCode());
        verify(passwordResetService).resetPassword("token", "NewPassword1", 1L);
    }

    @Test
    void tokenRevocationController_revokeOwn_returns204() {
        when(revocationRepository.findByJti("jti-1")).thenReturn(Optional.empty());
        TokenRevocationController controller = new TokenRevocationController(
                revocationRepository, revocationService);

        var response = controller.revokeOwn(jwt());
        assertEquals(HttpStatus.NO_CONTENT, response.getStatusCode());
        verify(revocationRepository).save(any());
    }

    @Test
    void tokenRevocationController_revokeAllForUser_returns204() {
        TokenRevocationController controller = new TokenRevocationController(
                revocationRepository, revocationService);
        var response = controller.revokeAllForUser(42L);
        assertEquals(HttpStatus.NO_CONTENT, response.getStatusCode());
        verify(revocationService).revokeAllTokens(42L);
    }
}
