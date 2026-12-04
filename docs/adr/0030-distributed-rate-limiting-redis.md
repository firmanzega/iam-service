# ADR-0030: Distributed Rate Limiting with Redis

**Status:** Accepted — 2026-12-04, deployed as `iam-service:1.3.1`. No Redis instance exists in production yet, so the limiter runs in its documented fail-open mode (ADR §4); the Redis path itself has not been exercised in production
**Date:** 2026-11-30
**Author:** solution-architect
**Feature:** B4 — Distributed rate limiting (Redis)

## 1. Context & Problem

The current `RateLimitFilter` stores request counters in a `ConcurrentHashMap`
inside the JVM. This works for a single instance but is **per-instance only**.
In a multi-instance deployment (multiple containers behind a load balancer), a
client can send `max-requests × instance-count` requests per window, effectively
multiplying the allowed burst. This weakens brute-force protection on login
endpoints.

The security model (`docs/security.md`) already lists this as a known gap:
"Rate limiter per instance — batas efektifnya beberapa kali lebih longgar."

## 2. Decision

Replace the in-memory rate limiter with a **Redis-backed counter**:

- New infrastructure class `infrastructure/rate-limit/RedisRateLimiter`
  implementing a port `domain/security/RateLimiter` (new port).
- `RateLimitFilter` delegates to `RateLimiter` instead of the local map.
- Redis key format: `iam:ratelimit:{clientKey}:{path}` where `clientKey` is the
  client IP (trusted via `forward-headers-strategy=native` only from internal
  proxy).
- Atomic check-and-increment via a **Lua script** executed in Redis, so the
  counter read and increment happen in a single round-trip with no race.
- TTL on the Redis key equal to the window duration (auto-expiry, no cleanup
  job needed).
- **Fail-open behavior:** If Redis is unreachable, requests are allowed and a
  WARN log is emitted. Availability is prioritized over strict rate limiting
  during cache outage.
- Configuration: `iam.rate-limit.redis.host`, `port`, `password` (optional),
  `timeout`. Existing `iam.rate-limit.max-requests`, `window`, `cleanup-interval`
  retained for semantics (cleanup interval becomes no-op with Redis TTL).

## 3. Alternatives Considered

| Alternative | Pros | Cons | Rejected because |
|-------------|------|------|------------------|
| Keep in-memory, accept per-instance limit | Zero new dependency | Ineffective in multi-instance deployment | Does not close the known gap |
| API gateway rate limiting (before service) | Centralized, no app change | Depends on gateway capabilities; not all deployments have one | Service should be self-protecting |
| Redis + local hybrid (local check first, Redis confirm) | Lower latency | More complex, two sources of truth | Unnecessary complexity; Redis round-trip is fast |
| Token bucket algorithm | Smoother burst handling | More complex state; fixed-window is sufficient for auth endpoints | Fixed-window is simpler and adequate |

## 4. Consequences & Trade-offs

**Positive:**
- Correct rate limiting across all instances (shared counter).
- Auto-expiry via Redis TTL (no manual cleanup job).
- Fail-open preserves service availability during Redis outage.
- Lua script guarantees atomicity.

**Negative / Risks:**
- New infrastructure dependency: Redis must be deployed and operated.
- Network latency added to every rate-limited request (typically <1ms on LAN).
- Fail-open means no rate limiting during Redis outage (accepted trade-off for
  availability).
- Redis connection string is a new secret to manage.

**Trade-off accepted:** The operational cost of Redis is justified by correct
rate limiting in multi-instance production. Fail-open is chosen because a
completely unavailable login is worse than a briefly unrate-limited one.

## 5. Related Documents

- `docs/01-PRD.md` — Package B requirement for distributed rate limiting
- `docs/03-ARCHITECTURE.md` — `domain/security/RateLimiter` port, Redis dependency
- `docs/07-DEPLOYMENT.md` — Redis deployment, connection string secret
- `docs/security.md` — threat model updated (rate limiter bypass risk removed)
