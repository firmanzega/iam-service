package id.osprey.iamservice.config;

import id.osprey.iamservice.domain.security.RateLimiter;
import id.osprey.iamservice.infrastructure.rate.limit.RedisRateLimiter;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Configuration for Redis-backed distributed rate limiting.
 *
 * Connection details come from environment variables so no credentials are
 * committed to the repository. If Redis is not configured, the rate limiter
 * fails open (allows requests) instead of blocking the service.
 */
@Configuration
@EnableConfigurationProperties(IamProperties.class)
public class RedisConfig {

    @Bean
    LettuceConnectionFactory lettuceConnectionFactory(IamProperties properties) {
        IamProperties.Redis redis = properties.redis();
        if (redis == null || redis.host() == null || redis.host().isBlank()) {
            // Redis not configured; return a factory that will fail fast.
            // The rate limiter catches the exception and fails open.
            return new LettuceConnectionFactory(
                    new RedisStandaloneConfiguration("localhost", 6379));
        }

        RedisStandaloneConfiguration config = new RedisStandaloneConfiguration(
                redis.host(), redis.port());
        if (redis.password() != null && !redis.password().isBlank()) {
            config.setPassword(redis.password());
        }
        return new LettuceConnectionFactory(config);
    }

    @Bean
    StringRedisTemplate stringRedisTemplate(LettuceConnectionFactory connectionFactory) {
        return new StringRedisTemplate(connectionFactory);
    }

    /**
     * Registers the Redis-backed rate limiter with values from IamProperties.
     *
     * A @Bean factory method is used instead of @Component because the
     * limiter needs primitive `long maxRequests` and `Duration window`
     * parameters, which Spring cannot autowire directly.
     */
    @Bean
    RateLimiter redisRateLimiter(StringRedisTemplate redis, IamProperties properties) {
        IamProperties.RateLimit limit = properties.rateLimit();
        return new RedisRateLimiter(
                redis,
                limit != null ? limit.maxRequests() : 20,
                limit != null ? limit.window() : java.time.Duration.ofMinutes(1));
    }
}
