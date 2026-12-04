# ADR-0029: Forgot Password via Email Reset Token

**Status:** Accepted — 2026-12-04, deployed as `iam-service:1.3.1`. Email delivery is `log-only` in production until Brevo SMTP credentials are configured
**Date:** 2026-11-30
**Author:** solution-architect
**Feature:** B3 — Forgot password / email reset

## 1. Context & Problem

Password reset is currently ADMIN-only (`PUT /v1/users/{id}/reset-password`).
Users who forget their password cannot recover access without contacting an
ADMIN. This is a common support ticket and poor user experience.

## 2. Decision

Adopt **forgot-password with time-limited, single-use reset token sent by email**:

- New public endpoint `POST /v1/auth/forgot-password`. Request body: `email`
  (or identifier) + `organizationId` (tenant context).
- Server looks up the user by email within the tenant. If found, creates a
  `PasswordResetToken` aggregate: token (random UUID), userId, expiresAt (1
  hour), usedAt (null). If not found, returns generic success message to prevent
  email enumeration (same pattern as login: identical response for known and
  unknown users).
- Server sends reset email containing a link with the token. Channel via
  `NotificationPort`; **SendGrid** is the selected email service provider
  (free tier, 100 email/hari). SMTP implementation is deferred until Tahap 4
  (BE); token logged in dev. Specific SMTP configuration is managed via
  environment variables, not committed to repository.
- User clicks link → `POST /v1/auth/reset-password` with `token` + `newPassword`.
  Server validates token (exists, not expired, not used), validates new password
  via `PasswordPolicy`, marks token USED, updates user password hash, clears
  failed logins, **revokes all sessions and refresh tokens** for the user,
  audits as `PASSWORD_RESET`.
- Reset token is single-use and expires after 1 hour.
- Cleanup job removes expired reset tokens daily.

## 3. Alternatives Considered

| Alternative | Pros | Cons | Rejected because |
|-------------|------|------|------------------|
| Security questions | No email dependency | Weak security, answers often guessable or discoverable | Below modern security standards |
| ADMIN-only reset (current) | Full control, audited | Poor UX, high support burden | User wants self-service |
| SMS reset | No email dependency | SIM swapping, carrier cost, phone PII | Email is preferred channel |
| Reset link valid indefinitely | No expiry pressure | Long window for token theft | Security risk; short TTL is standard |

## 4. Consequences & Trade-offs

**Positive:**
- Self-service account recovery.
- Email enumeration protected (generic response).
- All sessions revoked on reset: stolen refresh tokens are invalidated.
- Audit trail for every reset (actor = user themselves).

**Negative / Risks:**
- Depends on email channel (SMTP deferred).
- If attacker has access to victim's email, they can reset the password.
  Mitigation: short TTL (1h), single-use, all sessions revoked.
- Reset endpoint is public; rate-limited by existing filter.

**Trade-off accepted:** Email-based reset is the industry standard for
self-service recovery. SMTP implementation deferred to keep scope manageable.

## 5. Related Documents

- `docs/01-PRD.md` — Package B user stories for forgot password
- `docs/03-ARCHITECTURE.md` — `domain/auth/PasswordResetToken`, `PasswordResetService`
- `docs/04-API-SPEC.yaml` — `/v1/auth/forgot-password`, `/v1/auth/reset-password`
- `docs/security.md` — threat model for reset token abuse
