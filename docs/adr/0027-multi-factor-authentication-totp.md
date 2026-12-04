# ADR-0027: Multi-Factor Authentication with TOTP

**Status:** Accepted — 2026-12-04, deployed as `iam-service:1.3.1` at `https://api.fzsolution.my.id`
**Date:** 2026-11-30
**Author:** solution-architect
**Feature:** B1 — MFA (TOTP per RFC 6238)

## 1. Context & Problem

The `iam-service` authenticates users with a single factor: username/email +
password. If a password is compromised (credential stuffing, phishing, malware),
the attacker gains full access. Auditors and customers increasingly require
multi-factor authentication (MFA) to reach NIST SP 800-63B Assurance Level 2.

Current login flow: `POST /v1/auth/login` → access token (15 min) + refresh token
(7 days). No second factor is challenged.

## 2. Decision

Adopt **Time-based One-Time Password (TOTP)** as the MFA method:

- New domain aggregate `MfaDevice` per user: secret key (base32-encoded), enabled
  flag, createdAt, lastVerifiedAt, tenantId.
- New port `MfaRepository` in `domain/mfa/`, implemented in
  `infrastructure/persistence/` as JPA entity + adapter.
- New use case `application/mfa/MfaService`: enroll, verify, disable, list
  backup codes, validate OTP during login.
- New REST adapter `adapter/rest/MfaController` with endpoints under
  `/v1/auth/mfa/*`.
- Backup codes: 8 single-use codes, stored as SHA-256 hashes, generated at
  enrollment and shown to the user once.
- Enrollment is user-initiated (not forced globally). A per-user `mfaEnabled`
  flag gates whether OTP is required at login.
- Login flow when `mfaEnabled=true`: password validated first → server returns
  HTTP 200 with `mfaRequired=true` and a short-lived **MFA challenge token**
  (JWT, 5 minutes, claims: `purpose=mfa_challenge`, `sub`, `tenant_id`,
  `session_id`) instead of an access/refresh token pair. The client then calls
  `POST /v1/auth/mfa/verify` with `challengeToken` + 6-digit OTP to obtain the
  full token pair. No server-side challenge state is stored.
- `TokenResponse` gains backward-compatible optional fields `mfaRequired`
  (default false) and `challengeToken` (nullable). Existing clients that ignore
  unknown fields keep working.
- TOTP window: 30 seconds, 1-step lookahead/behind tolerance (standard).

## 3. Alternatives Considered

| Alternative | Pros | Cons | Rejected because |
|-------------|------|------|------------------|
| SMS OTP | Familiar to users | SIM swapping, carrier dependency, cost per message, phone number PII | Lower security than TOTP; operational cost |
| WebAuthn / Passkeys | Phishing-resistant, no shared secret | Browser/OS support complexity, no fallback for older devices, higher implementation effort | Deferred to future phase; TOTP is faster to ship |
| Email OTP | No new client app | Email is itself a single factor if password reset goes to same email | Does not meaningfully raise assurance |
| Push notification | Good UX | Requires mobile app, vendor lock-in, network dependency | Out of scope for backend-only service |

## 4. Consequences & Trade-offs

**Positive:**
- Raises authentication assurance to NIST SP 800-63B AL2.
- Backup codes provide account recovery if TOTP device is lost.
- Per-user opt-in: does not break existing users who do not enroll.

**Negative / Risks:**
- Enrolled users who lose their TOTP device and backup codes are locked out.
  Mitigation: ADMIN can disable MFA for a user (audited).
- Adds one extra round-trip to login (MFA challenge step).
- Secret key must be stored encrypted or hashed; if DB leaks, TOTP secrets are
  exposed. Mitigation: store secret encrypted at rest (field-level encryption)
  or treat MFA secret as sensitive and rotate on suspicion.

**Trade-off accepted:** TOTP is shared-secret based (not phishing-resistant like
WebAuthn), but offers the best security/implementation-effort balance for Phase
B1. The stateless MFA challenge token can be replayed within its 5-minute TTL
with a different OTP, but a TOTP code is valid only ~90 seconds (±1 step), so
the usable window is narrow. Accepted and to be monitored via audit logs.

**Alternatives rejected:** (1) separate `/v1/auth/login-mfa` endpoint — splits
login logic across two contracts and duplicates password validation; (2)
Redis-backed challenge state — adds state for a 5-minute window that a signed
JWT already covers.

## 5. Related Documents

- `docs/01-PRD.md` — Package B user stories for MFA
- `docs/03-ARCHITECTURE.md` — new `domain/mfa/` and `application/mfa/` packages
- `docs/04-API-SPEC.yaml` — `/v1/auth/mfa/*` endpoint definitions
- `docs/security.md` — threat model addition for MFA bypass / secret leakage
