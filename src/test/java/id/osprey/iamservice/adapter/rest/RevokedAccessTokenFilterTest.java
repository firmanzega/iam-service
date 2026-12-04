package id.osprey.iamservice.adapter.rest;

import id.osprey.iamservice.domain.auth.RevokedAccessToken;
import id.osprey.iamservice.domain.auth.RevokedAccessTokenRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.Base64;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RevokedAccessTokenFilterTest {

    private RevokedAccessTokenRepository repository;
    private RevokedAccessTokenFilter filter;

    @BeforeEach
    void setUp() {
        repository = mock(RevokedAccessTokenRepository.class);
        filter = new RevokedAccessTokenFilter(repository, new JsonMapper());
    }

    private String token(String payload) {
        String header = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"alg\":\"HS256\"}".getBytes());
        String body = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payload.getBytes());
        return header + "." + body + ".signature";
    }

    private MockHttpServletResponse call(String authHeader) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/v1/users");
        if (authHeader != null) {
            request.addHeader("Authorization", authHeader);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response;
    }

    @Test
    void noAuthorizationHeader_passesThrough() throws Exception {
        assertEquals(200, call(null).getStatus());
    }

    @Test
    void revokedJti_isRejected() throws Exception {
        String jwt = token("{\"jti\":\"jti-1\",\"sub\":\"42\",\"exp\":9999999999}");
        when(repository.findByJti("jti-1")).thenReturn(Optional.of(
                new RevokedAccessToken("jti-1", 42L, 1L, Instant.now(), Instant.now())));
        MockHttpServletResponse response = call("Bearer " + jwt);
        assertEquals(401, response.getStatus());
        assertTrue(response.getContentAsString().contains("token_revoked"));
    }

    @Test
    void allTokensRevokedForUser_isRejected() throws Exception {
        String jwt = token("{\"jti\":\"jti-2\",\"sub\":\"42\"}");
        when(repository.findByJti("jti-2")).thenReturn(Optional.empty());
        when(repository.findByJti("all:user:42")).thenReturn(Optional.of(
                new RevokedAccessToken("all:user:42", 42L, 1L, Instant.now(), Instant.now())));
        assertEquals(401, call("Bearer " + jwt).getStatus());
    }

    @Test
    void nonRevokedToken_passesThrough() throws Exception {
        String jwt = token("{\"jti\":\"jti-3\",\"sub\":\"42\"}");
        when(repository.findByJti(anyString())).thenReturn(Optional.empty());
        assertEquals(200, call("Bearer " + jwt).getStatus());
    }

    @Test
    void malformedToken_passesThrough() throws Exception {
        when(repository.findByJti(anyString())).thenReturn(Optional.empty());
        assertEquals(200, call("Bearer not-a-jwt").getStatus());
    }
}
