# ADR-0031: Access Token Blocklist for Instant Revocation

**Status:** Accepted — 2026-12-04, deployed as `iam-service:1.3.1` at `https://api.fzsolution.my.id`
**Date:** 2026-11-30
**Author:** solution-architect
**Feature:** B5 — Access token blocklist (instant revocation)

## 1. Context & Problem

Access tokens are JWTs with a 15-minute TTL. They are **not revocable** once
issued: the server does not store them, and validation is stateless. If an
access token is stolen, it remains valid until expiry (maximum 15 minutes).

The security model (`docs/security.md`) lists this as a known gap:
"Pencabutan sesi tidak membatalkan access token. Access token yang sudah
terbit tetap berlaku sampai kedaluwarsa, paling lama 15 menit. Pencabutan
access token secara langsung butuh daftar cabut terpusat, yang belum ada."

For incident response (stolen token, compromised user, immediate termination),
15 minutes is too long.

## 2. Decision

Adopt an **access token blocklist (revocation list)**:

- New table `revoked_access_tokens`: `jti` (JWT ID, PK), `user_id`, `tenant_id`,
  `expires_at`, `created_at`, `reason` (optional).
- Every JWT access token already carries a `jti` claim (UUID, from
  `JwtTokenService.issueAccessToken`). This is reused as the blocklist key.
- New domain aggregate `RevokedAccessToken` + port
  `RevokedAccessTokenRepository` in `domain/auth/`, implemented in
  `infrastructure/persistence/` as JPA entity + adapter.
- New filter `RevokedAccessTokenFilter` inserted in the Spring Security filter
  chain **before** `BearerTokenAuthenticationFilter`. It extracts the `jti`
  from the incoming Bearer token (without signature verification — `jti` is in
  the JWT payload/header, readable from an unsigned token) and checks the
  blocklist. If present, returns 401 `token_revoked`.
- Endpoints to revoke: `DELETE /v1/auth/tokens/revoke` (revoke own access token
  by jti), `DELETE /v1/admin/users/{id}/tokens/revoke` (ADMIN revokes all of a
  user's tokens — adds all active jti values to blocklist).
- Cleanup job removes expired blocklist entries hourly (matching access token
  TTL of 15 min, entries are short-lived).
- Blocklist check is cached briefly (e.g., 30 seconds) to avoid DB hit on every
  request; cache invalidated on revocation.

## 3. Alternatives Considered

| Alternative | Pros | Cons | Rejected because |
|-------------|------|------|------------------|
| Short TTL only (current) | Simple, no storage | Up to 15 minutes of stolen-token usability | Too slow for incident response |
| Blocklist in Redis | Fast, TTL automatic | New dependency (Redis already added by ADR-0030) | Redis is already being added; could reuse |
| Blocklist in PostgreSQL | No new dependency, ACID, consistent with auth data | Slightly slower than Redis | Acceptable; access token checks are not on the hottest path compared to DB-backed refresh token checks already done |
| Token introspection endpoint | Centralized revocation | Requires clients to call introspection on every use; breaks stateless JWT benefit | Not adopted; blocklist filter is simpler |

## 4. Consequences & Trade-offs

**Positive:**
- Access tokens can be revoked immediately (within cache TTL window).
- Stolen token usefulness reduced to near-zero after revocation.
- ADMIN can force-logout a user by revoking all their access tokens.
- Reuses existing `jti` claim; no token format change.

**Negative / Risks:**
- Every authenticated request incurs a blocklist lookup (mitigated by short
  cache and existing DB connection pool).
- Blocklist table growth is bounded by TTL cleanup (15 min entries).
- Cache inconsistency window: a revoked token may still work for up to cache
  TTL (e.g., 30 seconds).

**Trade-off accepted:** PostgreSQL blocklist is chosen to avoid another
infrastructure component. The 30-second cache window is acceptable for most
incident-response scenarios; for stricter needs, cache can be disabled.

## 5. Related Documents

- `docs/01-PRD.md` — Package B requirement for instant access token revocation
- `docs/03-ARCHITECTURE.md` — `domain/auth/RevokedAccessToken`, `RevokedAccessTokenFilter`
- `docs/04-API-SPEC.yaml` — `DELETE /v1/auth/tokens/revoke`,
  `DELETE /v1/admin/users/{id}/tokens/revoke`
- `docs/security.md` — threat model updated (access token revocation added)
