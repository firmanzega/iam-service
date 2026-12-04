package id.osprey.iamservice.infrastructure.rate.limit;

import id.osprey.iamservice.domain.security.RateLimiter;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Redis-backed distributed rate limiter.
 *
 * Uses a single Redis key per (client, path) pair with an atomic INCR plus
 * EXPIRE via a Lua script. The key auto-expires after the window duration,
 * so no cleanup job is needed.
 *
 * Fail-open: if Redis is unreachable, requests are allowed and a warning is
 * logged. Availability is prioritized over strict rate limiting during cache
 * outage.
 */
public class RedisRateLimiter implements RateLimiter {

    private static final String RATE_LIMIT_SCRIPT =
            "local current = redis.call('INCR', KEYS[1]) " +
            "if current == 1 then " +
            "    redis.call('EXPIRE', KEYS[1], ARGV[1]) " +
            "end " +
            "return current";

    private static final DefaultRedisScript<Long> SCRIPT =
            new DefaultRedisScript<>(RATE_LIMIT_SCRIPT, Long.class);

    private final StringRedisTemplate redis;
    private final long maxRequests;
    private final long windowSeconds;

    public RedisRateLimiter(StringRedisTemplate redis,
                            long maxRequests,
                            Duration window) {
        this.redis = redis;
        this.maxRequests = maxRequests;
        this.windowSeconds = window.getSeconds();
    }

    @Override
    public boolean isRateLimited(String clientKey, String path) {
        String key = "iam:ratelimit:" + clientKey + ":" + path;
        try {
            List<String> keys = Collections.singletonList(key);
            List<String> args = Collections.singletonList(String.valueOf(windowSeconds));
            Long current = redis.execute(SCRIPT, keys, args);
            return current != null && current > maxRequests;
        } catch (Exception ex) {
            // Fail-open on Redis outage: allow the request but warn.
            org.slf4j.LoggerFactory.getLogger(RedisRateLimiter.class)
                    .warn("Redis rate limiter unavailable, allowing request: {}", ex.getMessage());
            return false;
        }
    }

    @Override
    public Duration remainingWindow(String clientKey, String path) {
        String key = "iam:ratelimit:" + clientKey + ":" + path;
        try {
            Long ttl = redis.getExpire(key, TimeUnit.SECONDS);
            return ttl != null && ttl > 0
                    ? Duration.ofSeconds(ttl)
                    : Duration.ZERO;
        } catch (Exception ex) {
            return Duration.ZERO;
        }
    }
}
