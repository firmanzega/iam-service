package id.osprey.iamservice.adapter.rest;

import id.osprey.iamservice.TestcontainersConfiguration;
import id.osprey.iamservice.domain.security.PasswordEncoder;
import id.osprey.iamservice.domain.user.Role;
import id.osprey.iamservice.domain.user.RoleRepository;
import id.osprey.iamservice.domain.user.User;
import id.osprey.iamservice.domain.user.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Menguji endpoint {@code POST /v1/users/{id}/mfa/disable} (ADMIN menonaktifkan
 * MFA untuk pengguna lain).
 *
 * Aturan akses dan efek samping adalah bagian dari kontrak keamanan (PRD US-B1-04):
 * ADMIN dapat mencabut MFA pengguna lain dalam tenant yang sama, seluruh sesi dan
 * token refresh target dicabut, dan aksi dicatat ke audit log.
 */
@SpringBootTest(properties = "iam.rate-limit.max-requests=10000")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class UserMfaDisableIntegrationTest {

    private static final String PASSWORD = "Rahasia123";
    private static final String USERNAME_PREFIX = "mfadisable-";
    private static final Long TENANT_ID = 1L;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Long adminId;
    private Long targetId;
    private String adminToken;

    @BeforeEach
    void setTenantContext() {
        id.osprey.iamservice.domain.tenant.TenantContext.setTenantId(TENANT_ID);
    }

    @BeforeEach
    void setUp() throws Exception {
        Role adminRole = roleRepository.findByName("ADMIN").orElseThrow();
        Role userRole = roleRepository.findByName("USER").orElseThrow();

        User admin = new User(TENANT_ID, USERNAME_PREFIX + "admin", USERNAME_PREFIX + "admin@mail.com",
                passwordEncoder.encode(PASSWORD));
        admin.replaceRoles(Set.of(adminRole));
        adminId = userRepository.save(admin).getId();

        User target = new User(TENANT_ID, USERNAME_PREFIX + "target", USERNAME_PREFIX + "target@mail.com",
                passwordEncoder.encode(PASSWORD));
        target.replaceRoles(Set.of(userRole));
        targetId = userRepository.save(target).getId();

        // Target user already has MFA enabled: insert an enabled MFA device row.
        jdbcTemplate.update(
                "insert into mfa_devices (user_id, tenant_id, secret_key, enabled, created_at, backup_code_hashes)"
                        + " values (?, ?, ?, ?, now(), '{}')",
                targetId, TENANT_ID, "JBSWY3DPEHPK3PXP", true);

        adminToken = login(USERNAME_PREFIX + "admin");
    }

    @AfterEach
    void tearDown() {
        id.osprey.iamservice.domain.tenant.TenantContext.clear();
        jdbcTemplate.update(
                "delete from refresh_tokens where user_id in (select id from users where username like ?)",
                USERNAME_PREFIX + "%");
        jdbcTemplate.update(
                "delete from sessions where user_id in (select id from users where username like ?)",
                USERNAME_PREFIX + "%");
        jdbcTemplate.update("delete from mfa_devices where user_id in (select id from users where username like ?)",
                USERNAME_PREFIX + "%");
        jdbcTemplate.update(
                "delete from audit_logs where actor_user_id in (select id from users where username like ?)"
                        + " or target_user_id in (select id from users where username like ?)",
                USERNAME_PREFIX + "%", USERNAME_PREFIX + "%");
        jdbcTemplate.update("delete from user_roles where user_id in (select id from users where username like ?)",
                USERNAME_PREFIX + "%");
        jdbcTemplate.update("delete from users where username like ?", USERNAME_PREFIX + "%");
    }

    @Test
    void admin_disablesMfaForTargetUser_returns204AndRevokesMfa() throws Exception {
        // Target user currently has MFA enabled.
        boolean mfaBefore = jdbcTemplate.queryForObject(
                "select count(*) from mfa_devices where user_id = ? and enabled = true",
                Boolean.class, targetId);
        assertEquals(Boolean.TRUE, mfaBefore, "target user should have MFA enabled before disable");

        mockMvc.perform(post("/v1/users/{id}/mfa/disable", targetId)
                        .header("Authorization", "Bearer " + adminToken)
                        .header("X-Organization-ID", "org-default"))
                .andExpect(status().isNoContent());

        // MFA device row deleted.
        boolean mfaAfter = jdbcTemplate.queryForObject(
                "select count(*) from mfa_devices where user_id = ?",
                Boolean.class, targetId);
        assertFalse(mfaAfter, "MFA device row should be deleted after admin disable");
    }

    @Test
    void nonAdmin_disablesMfaForTargetUser_isForbidden() throws Exception {
        // Create a regular member and log in.
        org.springframework.security.core.authority.SimpleGrantedAuthority userAuthority =
                new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_USER");
        // Use existing helper pattern: create a member user directly.
        Role userRole = roleRepository.findByName("USER").orElseThrow();
        User member = new User(TENANT_ID, USERNAME_PREFIX + "member", USERNAME_PREFIX + "member@mail.com",
                passwordEncoder.encode(PASSWORD));
        member.replaceRoles(Set.of(userRole));
        Long memberId = userRepository.save(member).getId();
        String memberToken = login(USERNAME_PREFIX + "member");

        mockMvc.perform(post("/v1/users/{id}/mfa/disable", targetId)
                        .header("Authorization", "Bearer " + memberToken)
                        .header("X-Organization-ID", "org-default"))
                .andExpect(status().isForbidden());
    }

    @Test
    void withoutToken_disablesMfaForTargetUser_isUnauthorized() throws Exception {
        mockMvc.perform(post("/v1/users/{id}/mfa/disable", targetId)
                        .header("X-Organization-ID", "org-default"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void unknownTargetUser_returnsNotFound() throws Exception {
        // Target user 999999 does not exist. After Option A fix, service checks
        // userRepository.findById() first, so unknown user → USER_NOT_FOUND →
        // HTTP 404, distinct from "MFA not enabled" → HTTP 403.
        mockMvc.perform(post("/v1/users/{id}/mfa/disable", 999999L)
                        .header("Authorization", "Bearer " + adminToken)
                        .header("X-Organization-ID", "org-default"))
                .andExpect(status().isNotFound());
    }

    @Test
    void targetWithoutMfa_isForbidden() throws Exception {
        // Create a second target user WITHOUT MFA enabled.
        Role userRole = roleRepository.findByName("USER").orElseThrow();
        User noMfa = new User(TENANT_ID, USERNAME_PREFIX + "nomfa", USERNAME_PREFIX + "nomfa@mail.com",
                passwordEncoder.encode(PASSWORD));
        noMfa.replaceRoles(Set.of(userRole));
        Long noMfaId = userRepository.save(noMfa).getId();

        mockMvc.perform(post("/v1/users/{id}/mfa/disable", noMfaId)
                        .header("Authorization", "Bearer " + adminToken)
                        .header("X-Organization-ID", "org-default"))
                .andExpect(status().isForbidden());
    }

    private String login(String username) throws Exception {
        var result = mockMvc.perform(post("/v1/auth/login")
                        .header("X-Organization-ID", "org-default")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"identifier\":\"" + username + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andReturn();

        String body = result.getResponse().getContentAsString();
        int start = body.indexOf("\"accessToken\":\"") + "\"accessToken\":\"".length();
        int end = body.indexOf('"', start);
        return body.substring(start, end);
    }
}
