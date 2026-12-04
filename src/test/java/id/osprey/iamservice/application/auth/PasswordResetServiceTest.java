package id.osprey.iamservice.application.auth;

import id.osprey.iamservice.application.notification.NotificationPort;
import id.osprey.iamservice.domain.auth.PasswordResetToken;
import id.osprey.iamservice.domain.auth.PasswordResetTokenRepository;
import id.osprey.iamservice.domain.auth.TokenRevocationService;
import id.osprey.iamservice.domain.security.PasswordEncoder;
import id.osprey.iamservice.domain.shared.DomainException;
import id.osprey.iamservice.domain.tenant.TenantContext;
import id.osprey.iamservice.domain.user.User;
import id.osprey.iamservice.domain.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PasswordResetServiceTest {

    private UserRepository userRepository;
    private PasswordResetTokenRepository tokenRepository;
    private PasswordEncoder passwordEncoder;
    private TokenRevocationService revocationService;
    private NotificationPort notificationPort;
    private PasswordResetService service;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        tokenRepository = mock(PasswordResetTokenRepository.class);
        passwordEncoder = mock(PasswordEncoder.class);
        revocationService = mock(TokenRevocationService.class);
        notificationPort = mock(NotificationPort.class);
        service = new PasswordResetService(
                userRepository, tokenRepository, passwordEncoder, revocationService, notificationPort);
        TenantContext.setTenantId(1L);
    }

    private User user() {
        return new User(1L, "alice", "alice@example.com", "old-hash", true, 0, null, null, null, 0L, Set.of());
    }

    @Test
    void forgotPassword_existingEmail_createsTokenAndSendsEmail() {
        when(userRepository.findByUsernameOrEmail(anyString(), anyString(),
                org.mockito.ArgumentMatchers.eq(1L))).thenReturn(Optional.of(user()));

        PasswordResetService.ForgotPasswordResult result =
                service.forgotPassword("alice@example.com", 1L);

        assertEquals("RESET_TOKEN_SENT", result.status());
        verify(tokenRepository).save(any(PasswordResetToken.class));
        verify(notificationPort).sendEmail(anyString(), anyString(), anyString());
    }

    @Test
    void forgotPassword_unknownEmail_noTokenButSameResponse() {
        when(userRepository.findByUsernameOrEmail(anyString(), anyString(),
                org.mockito.ArgumentMatchers.eq(1L))).thenReturn(Optional.empty());

        PasswordResetService.ForgotPasswordResult result =
                service.forgotPassword("unknown@example.com", 1L);

        assertEquals("RESET_TOKEN_SENT", result.status());
        verify(tokenRepository, never()).save(any(PasswordResetToken.class));
        verify(notificationPort, never()).sendEmail(anyString(), anyString(), anyString());
    }

    @Test
    void resetPassword_validToken_changesPasswordAndRevokesAllTokens() {
        User user = user();
        PasswordResetToken token = new PasswordResetToken(
                1L, "token-123", 1L, 1L, Instant.now().plusSeconds(3600), null);
        when(tokenRepository.findByToken("token-123")).thenReturn(Optional.of(token));
        when(userRepository.findById(1L, 1L)).thenReturn(Optional.of(user));
        when(passwordEncoder.encode("NewPassword1")).thenReturn("new-hash");

        service.resetPassword("token-123", "NewPassword1", 1L);

        assertEquals("new-hash", user.getPasswordHash());
        verify(userRepository).save(user);
        verify(revocationService).revokeAllTokens(1L);
    }

    @Test
    void resetPassword_unknownToken_throwsNotFound() {
        when(tokenRepository.findByToken("unknown")).thenReturn(Optional.empty());
        assertThrows(DomainException.class,
                () -> service.resetPassword("unknown", "NewPassword1", 1L));
    }

    @Test
    void resetPassword_expiredToken_throwsConflict() {
        PasswordResetToken token = new PasswordResetToken(
                1L, "token-123", 1L, 1L, Instant.now().minusSeconds(60), null);
        when(tokenRepository.findByToken("token-123")).thenReturn(Optional.of(token));
        assertThrows(DomainException.class,
                () -> service.resetPassword("token-123", "NewPassword1", 1L));
    }
}
