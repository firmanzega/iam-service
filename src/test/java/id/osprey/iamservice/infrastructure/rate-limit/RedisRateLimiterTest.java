package id.osprey.iamservice.infrastructure.rate.limit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RedisRateLimiterTest {

    private StringRedisTemplate redis;
    private RedisRateLimiter limiter;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redis = mock(StringRedisTemplate.class);
        limiter = new RedisRateLimiter(redis, 3, Duration.ofMinutes(1));
    }

    @Test
    void withinLimit_isNotRateLimited() {
        when(redis.execute(any(DefaultRedisScript.class), any(List.class), any(Object[].class)))
                .thenReturn(1L, 2L, 3L);
        assertFalse(limiter.isRateLimited("10.0.0.1", "/v1/auth/login"));
        assertFalse(limiter.isRateLimited("10.0.0.1", "/v1/auth/login"));
        assertFalse(limiter.isRateLimited("10.0.0.1", "/v1/auth/login"));
    }

    @Test
    void beyondLimit_isRateLimited() {
        when(redis.execute(any(DefaultRedisScript.class), any(List.class), any(Object[].class)))
                .thenReturn(4L);
        assertTrue(limiter.isRateLimited("10.0.0.1", "/v1/auth/login"));
    }

    @Test
    void redisFailure_failsOpen() {
        when(redis.execute(any(DefaultRedisScript.class), any(List.class), any(Object[].class)))
                .thenThrow(new RuntimeException("Redis down"));
        assertFalse(limiter.isRateLimited("10.0.0.1", "/v1/auth/login"));
    }

    @Test
    void remainingWindow_readsTtl() {
        when(redis.getExpire(anyString(), any(java.util.concurrent.TimeUnit.class))).thenReturn(45L);
        assertEquals(45, limiter.remainingWindow("10.0.0.1", "/v1/auth/login").getSeconds());
    }
}
