package id.osprey.iamservice.config;

import id.osprey.iamservice.domain.security.RateLimiter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RateLimitFilterTest {

    private RateLimitFilter filter;
    private RateLimiter rateLimiter;

    @BeforeEach
    void setUp() {
        rateLimiter = mock(RateLimiter.class);
        filter = new RateLimitFilter(properties(), rateLimiter, new JsonMapper());
    }

    private IamProperties properties() {
        return new IamProperties(
                new IamProperties.Jwt("kunci-rahasia-yang-panjang-sekali-1234567890",
                        "iam-service", Duration.ofMinutes(15), Duration.ofDays(7), null),
                new IamProperties.Cors(List.of("http://localhost:3000")),
                new IamProperties.Login(5, Duration.ofMinutes(15)),
                new IamProperties.RateLimit(3, Duration.ofMinutes(1), Duration.ofMinutes(10)),
                new IamProperties.RefreshTokenCleanup(true, Duration.ofHours(1)),
                new IamProperties.SessionCleanup(true, Duration.ofHours(1)),
                new IamProperties.SecurityRejectionStats(true, Duration.ofDays(30), Duration.ofHours(1)),
                null);
    }

    private MockHttpServletResponse callFilter(String uri, boolean limited) throws Exception {
        when(rateLimiter.isRateLimited(anyString(), anyString())).thenReturn(limited);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", uri);
        request.setRemoteAddr("10.0.0.1");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());
        return response;
    }

    @Test
    void requestsWithinLimit_arePassedThrough() throws Exception {
        MockHttpServletResponse response = callFilter("/v1/auth/login", false);
        assertEquals(200, response.getStatus(), "permintaan seharusnya lolos");
    }

    @Test
    void requestBeyondLimit_isRejectedWithTooManyRequests() throws Exception {
        MockHttpServletResponse response = callFilter("/v1/auth/login", true);

        assertEquals(429, response.getStatus());
        assertTrue(response.getContentAsString().contains("Too many requests"));
    }

    @Test
    void differentClientHasItsOwnCounter() throws Exception {
        when(rateLimiter.isRateLimited("10.0.0.1", "/v1/auth/login")).thenReturn(true);
        when(rateLimiter.isRateLimited("10.0.0.2", "/v1/auth/login")).thenReturn(false);

        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/v1/auth/login");
        request.setRemoteAddr("10.0.0.2");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertEquals(200, response.getStatus());
    }

    @Test
    void requestsOutsideAuthPath_areNotLimited() throws Exception {
        for (int i = 0; i < 10; i++) {
            MockHttpServletResponse response = callFilter("/v1/users", false);
            assertEquals(200, response.getStatus());
        }
    }
}
