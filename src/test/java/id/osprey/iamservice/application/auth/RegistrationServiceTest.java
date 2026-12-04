package id.osprey.iamservice.application.auth;

import id.osprey.iamservice.application.notification.NotificationPort;
import id.osprey.iamservice.domain.auth.RegistrationInvite;
import id.osprey.iamservice.domain.auth.RegistrationInviteRepository;
import id.osprey.iamservice.domain.security.PasswordEncoder;
import id.osprey.iamservice.domain.shared.DomainException;
import id.osprey.iamservice.domain.tenant.TenantContext;
import id.osprey.iamservice.domain.user.Role;
import id.osprey.iamservice.domain.user.RoleRepository;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RegistrationServiceTest {

    private UserRepository userRepository;
    private RoleRepository roleRepository;
    private RegistrationInviteRepository inviteRepository;
    private PasswordEncoder passwordEncoder;
    private NotificationPort notificationPort;
    private RegistrationService service;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        roleRepository = mock(RoleRepository.class);
        inviteRepository = mock(RegistrationInviteRepository.class);
        passwordEncoder = mock(PasswordEncoder.class);
        notificationPort = mock(NotificationPort.class);
        service = new RegistrationService(
                userRepository, roleRepository, inviteRepository, passwordEncoder, notificationPort);
        TenantContext.setTenantId(1L);
    }

    @Test
    void register_newUser_createsInviteAndSendsEmail() {
        when(userRepository.findByUsernameOrEmail(anyString(), anyString(), org.mockito.ArgumentMatchers.eq(1L)))
                .thenReturn(Optional.empty());
        when(passwordEncoder.encode("Password1")).thenReturn("hashed");
        when(notificationPort.sendEmail(anyString(), anyString(), anyString())).thenReturn(true);

        RegistrationService.RegistrationResult result =
                service.register("alice", "alice@example.com", "Password1", 1L);

        assertEquals("PENDING_VERIFICATION", result.status());
        assertEquals(24, result.expiresInHours());
        verify(inviteRepository).save(any(RegistrationInvite.class));
        verify(notificationPort).sendEmail(anyString(), anyString(), anyString());
    }

    @Test
    void register_duplicateUsernameOrEmail_throwsConflict() {
        when(userRepository.findByUsernameOrEmail(anyString(), anyString(), org.mockito.ArgumentMatchers.eq(1L)))
                .thenReturn(Optional.of(mock(User.class)));

        assertThrows(DomainException.class,
                () -> service.register("alice", "alice@example.com", "Password1", 1L));
    }

    @Test
    void verify_validToken_activatesUser() {
        RegistrationInvite invite = new RegistrationInvite(
                1L, "token-123", "alice@example.com", "hashed", 1L, Instant.now().plusSeconds(3600), null);
        when(inviteRepository.findByToken("token-123")).thenReturn(Optional.of(invite));
        when(roleRepository.findByNameIn(Set.of("USER"))).thenReturn(Set.of(new Role("USER")));

        RegistrationService.RegistrationResult result = service.verify("token-123", 1L);

        assertEquals("ACTIVE", result.status());
        verify(userRepository).save(any(User.class));
        verify(inviteRepository).save(invite);
    }

    @Test
    void verify_unknownToken_throwsNotFound() {
        when(inviteRepository.findByToken("unknown")).thenReturn(Optional.empty());
        assertThrows(DomainException.class, () -> service.verify("unknown", 1L));
    }

    @Test
    void verify_alreadyUsedToken_throwsConflict() {
        RegistrationInvite invite = new RegistrationInvite(
                1L, "token-123", "alice@example.com", "hashed", 1L,
                Instant.now().plusSeconds(3600), Instant.now().minusSeconds(60));
        when(inviteRepository.findByToken("token-123")).thenReturn(Optional.of(invite));
        assertThrows(DomainException.class, () -> service.verify("token-123", 1L));
    }
}
