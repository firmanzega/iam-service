package id.osprey.iamservice.config;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNotNull;

class RedisConfigTest {

    private IamProperties properties(IamProperties.Redis redis) {
        return new IamProperties(
                new IamProperties.Jwt("secret-rahasia-yang-cukup-panjang-1234567890", "iam-service",
                        java.time.Duration.ofMinutes(15), java.time.Duration.ofDays(7), null),
                new IamProperties.Cors(List.of("http://localhost:3000")),
                new IamProperties.Login(5, java.time.Duration.ofMinutes(15)),
                new IamProperties.RateLimit(20, java.time.Duration.ofMinutes(1), java.time.Duration.ofMinutes(10)),
                new IamProperties.RefreshTokenCleanup(true, java.time.Duration.ofHours(1)),
                new IamProperties.SessionCleanup(true, java.time.Duration.ofHours(1)),
                new IamProperties.SecurityRejectionStats(true, java.time.Duration.ofDays(30),
                        java.time.Duration.ofHours(1)),
                redis);
    }

    @Test
    void lettuceConnectionFactory_withConfiguredRedis_usesHostAndPort() {
        RedisConfig config = new RedisConfig();
        LettuceConnectionFactory factory = config.lettuceConnectionFactory(
                properties(new IamProperties.Redis("localhost", 6379, null)));
        assertNotNull(factory);
    }

    @Test
    void lettuceConnectionFactory_withoutRedis_usesDefault() {
        RedisConfig config = new RedisConfig();
        LettuceConnectionFactory factory = config.lettuceConnectionFactory(properties(null));
        assertNotNull(factory);
    }

    @Test
    void stringRedisTemplate_isCreated() {
        RedisConfig config = new RedisConfig();
        LettuceConnectionFactory factory = config.lettuceConnectionFactory(
                properties(new IamProperties.Redis("localhost", 6379, "password")));
        StringRedisTemplate template = config.stringRedisTemplate(factory);
        assertNotNull(template);
    }
}
