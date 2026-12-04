package id.osprey.iamservice.domain.security;

import java.time.Duration;

/**
 * Port for distributed rate limiting. Implementations may be in-memory
 * (single instance) or backed by a shared store (Redis) for multi-instance
 * deployments.
 *
 * Implementations must be thread-safe. The check-and-increment must be
 * atomic to avoid race conditions under concurrent requests.
 */
public interface RateLimiter {

    /**
     * Checks whether a request from the given client is within the rate
     * limit and records it if so.
     *
     * @param clientKey unique identifier for the client (e.g. IP address)
     * @param path      request path being limited
     * @return true if the request is rate-limited (should be rejected)
     */
    boolean isRateLimited(String clientKey, String path);

    /**
     * Returns the remaining window duration for the given client, or zero
     * if no data exists.
     */
    Duration remainingWindow(String clientKey, String path);
}
