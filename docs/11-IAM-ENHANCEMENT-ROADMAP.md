# IAM Enhancement Roadmap — Team-Workflow Phased Plan

> English (technical documentation per `team-workflow` standard).
>
> This document is the **single source of truth** for the next IAM enhancement
> program (Package B). It maps every feature to the 7-phase `team-workflow`
> lifecycle and names the accountable role for each phase.
>
> Status: **Draft — awaiting Boss approval before any code is written.**
> Owner: `solution-architect` (Tahap 3), with inputs from BA (Tahap 1), QA
> (Tahap 6), and SEC (Tahap 7).

---

## 1. Context & Scope

The `iam-service` is currently production-ready (`iam-service:1.2.1`, CR-2 deployed
2026-11-26). The pentest report (`docs/10-PENTEST.md`) found 0 Critical/High/Medium,
4 Informational. The security model (`docs/security.md`) explicitly lists known
gaps. This roadmap closes the highest-impact gaps first.

**In scope (Package B):**

| Phase | Feature | Priority | Driver |
|-------|---------|----------|--------|
| B1 | Multi-Factor Authentication (TOTP) | High | Auditor / NIST SP 800-63B assurance level 2 |
| B2 | Self-registration + email verification | High | Customer onboarding self-service |
| B3 | Forgot password / email reset | High | Account recovery without ADMIN intervention |
| B4 | Distributed rate limiting (Redis) | High | Multi-instance deployment correctness |
| B5 | Access token blocklist (instant revocation) | Medium | Incident response: kill stolen access token now |
| B6 | Breached password check (HIBP k-anonymity) | Medium | Credential stuffing protection |
| B7 | SAML/OIDC federation | Medium | Enterprise SSO integration |
| B8 | External append-only audit storage | Medium | WORM for audit integrity |
| B9 | Concurrent session limit | Low | Abuse prevention |
| B10 | SCIM 2.0 provisioning | Low | IdP-driven user lifecycle |

**Out of scope:** HRIS / User Info (separate project, ADR-0022 deleted),
per-tenant custom roles (ADR-0021: not adopted).

**Email provider decision:** Brevo (SMTP relay) selected for Package B.
Specific SMTP configuration (host, port, credentials) is implementation
detail and will be managed via environment variables, not committed to
documentation or repository.

---

## 2. Phase-by-Phase Design

### Tahap 1 — Business Analysis (Role: `senior-business-analyst`)

**Input:** `docs/01-PRD.md`, stakeholder requirements, auditor feedback.
**Output:** Updated `docs/01-PRD.md` with Package B acceptance criteria, user stories,
and Definition of Done per feature.

| Feature | User Story | Acceptance Criteria (summary) |
|---------|-----------|------------------------------|
| B1 MFA | As a user, I want to enroll TOTP so my account needs a second factor. | Enroll generates QR + secret; verify accepts 6-digit code; enforce per user; disable allowed. |
| B2 Self-registration | As a new user, I want to register myself with email verification. | Public endpoint; email token expires 24h; account starts PENDING; verified → ACTIVE. |
| B3 Forgot password | As a user, I want to reset my password via email. | Public endpoint; reset token expires 1h; single-use; revokes all sessions on success. |
| B4 Distributed RL | As an operator, I want rate limiting shared across instances. | Redis-backed counter; same `max-requests`/`window` semantics; fail-open if Redis down. |
| B5 Access token blocklist | As a security officer, I want to revoke a stolen access token immediately. | Blocklist table (jti + exp); checked on every authenticated request; 401 on match. |
| B6 Breached password | As a user, I want my new password checked against known breaches. | HIBP k-anonymity (first 5 hex of SHA-1); reject on match; no raw password sent. |
| B7 SAML/OIDC federation | As an enterprise, I want SSO via our IdP. | Metadata import; JIT provisioning; role mapping from IdP groups. |
| B8 External audit storage | As an auditor, I want audit logs in append-only storage. | Periodic copy to S3 Object Lock / immutable bucket; retention policy. |
| B9 Concurrent session limit | As an admin, I want to cap active sessions per user. | Configurable max; oldest session revoked on new login beyond limit. |
| B10 SCIM | As an IdP admin, I want to provision users via SCIM. | SCIM 2.0 endpoints; create/read/update/delete; group mapping. |

**Role lock:** Only BA may edit `docs/01-PRD.md`. SA reviews for architectural
impact but does not write PRD content.

---

### Tahap 2 — UI/UX Design (Role: `senior-ui-ux-designer`)

**Status: N/A.** `iam-service` is backend-only (see `docs/02-UI-UX-DESIGN.md`).
All clients consume REST API directly. No frontend work required for Package B.

If a self-service portal is later built by another team, this phase would
produce wireframes for: MFA enrollment, registration, forgot password, device
session management.

---

### Tahap 3 — Architecture & API Contract (Role: `solution-architect`) ← CURRENT

**Input:** Approved PRD from Tahap 1.
**Output:**
- Updated `docs/03-ARCHITECTURE.md` (new components, data flow, NFR)
- Updated `docs/04-API-SPEC.yaml` (new endpoints, schemas, error codes)
- New ADRs in `docs/adr/`: `0027`–`0031` (see below)
- Updated `docs/WORKLOG.md`

**Key architectural decisions (to be recorded in ADRs):**

1. **MFA (TOTP):** New domain aggregate `MfaDevice` (secret, recovered codes, enabled flag).
   Port `MfaRepository`. Endpoints under `/v1/auth/mfa/*`. TOTP per RFC 6238.
   Backup codes: 8 single-use codes, stored hashed.

2. **Self-registration:** New aggregate `RegistrationInvite` (token, email, expiresAt,
   usedAt). Public endpoint `/v1/auth/register`. Email channel is an external
   dependency (abstracted behind `NotificationPort`; SMTP implementation deferred).

3. **Forgot password:** New aggregate `PasswordResetToken` (token, userId, expiresAt,
   usedAt). Public endpoint `/v1/auth/forgot-password`. Reset revokes all sessions.

4. **Distributed rate limiting:** Replace in-memory `RateLimitFilter` with Redis-backed
   counter (Lua script for atomic check-and-increment). Fallback: fail-open (allow)
   if Redis unreachable, log WARN. Key: `ip:path` or `userId:path` after auth.

5. **Access token blocklist:** New table `revoked_access_tokens` (jti PK, exp, userId,
   tenantId). Checked by a filter before Bearer token validation. Cleanup job removes
   expired entries hourly.

6. **Breached password check:** `PasswordPolicy` calls HIBP k-anonymity API
   (first 5 hex of SHA-1(password)). Circuit breaker: if API down, allow (fail-open)
   and log WARN.

**Role lock:** SA owns `docs/03-ARCHITECTURE.md`, `docs/04-API-SPEC.yaml`,
`docs/adr/*`, `docs/WORKLOG.md`. BA/QA/BE/SEC may not edit these directly.

---

### Tahap 4 — Backend Implementation (Role: `senior-backend-developer`)

**Input:** Approved architecture + API spec from Tahap 3.
**Output:** Java code, Flyway migrations, unit tests, integration tests.

| Feature | New packages / classes | Migrations |
|---------|----------------------|------------|
| B1 MFA | `domain/mfa/MfaDevice`, `domain/mfa/MfaRepository`, `application/mfa/MfaService`, `adapter/rest/MfaController` | `V14__mfa_devices.sql`, `V15__mfa_backup_codes.sql` |
| B2 Registration | `domain/auth/RegistrationInvite`, `application/auth/RegistrationService`, `adapter/rest/RegistrationController`, `application/notification/NotificationPort` | `V16__registration_invites.sql` |
| B3 Forgot password | `domain/auth/PasswordResetToken`, `application/auth/PasswordResetService` | `V17__password_reset_tokens.sql` |
| B4 Distributed RL | `infrastructure/rate-limit/RedisRateLimiter`, replace `RateLimitFilter` | None (Redis key only) |
| B5 Blocklist | `domain/auth/RevokedAccessToken`, `domain/auth/RevokedAccessTokenRepository`, `infrastructure/persistence/RevokedAccessTokenPersistenceAdapter` | `V18__revoked_access_tokens.sql` |
| B6 HIBP | `application/security/BreachedPasswordChecker`, `infrastructure/security/HibpClient` | None |
| B7 Federation | `application/auth/FederationService`, `adapter/rest/FederationController` | None (metadata config only) |
| B8 Audit export | `application/audit/AuditExportService`, `infrastructure/audit/AuditExportAdapter` | None |
| B9 Session limit | `application/auth/SessionLimitService` | None |
| B10 SCIM | `adapter/rest/scim/ScimController`, DTOs per SCIM 2.0 | None |

**Coding standards:** Clean Architecture preserved (`domain` zero framework imports).
Tenant-scoped queries preserved for all new tables. Optimistic locking where
applicable. `@PreAuthorize` on all mutating endpoints.

---

### Tahap 5 — Front-End Development (Role: `senior-frontend-developer`)

**Status: N/A.** Backend-only service. Clients (mobile/web) consume REST API.
OpenAPI/Swagger UI provides contract. If a self-service UI is commissioned later,
this phase produces the client consuming `/v1/auth/mfa/*`, `/v1/auth/register`,
`/v1/auth/forgot-password`.

---

### Tahap 6 — Quality Assurance (Role: `senior-qa-engineer`)

**Input:** Implemented code from Tahap 4.
**Output:** Updated `docs/06-TEST-PLAN.md`, test suites, coverage report.

| Test type | Coverage |
|-----------|----------|
| Unit | MFA TOTP generation/verify, backup code one-time use, registration invite expiry, password reset token expiry, blocklist check, HIBP client |
| Integration | MockMvc for all new endpoints, authorization matrix (ADMIN/AUDITOR/USER/OPS), tenant isolation on new tables, concurrent session limit enforcement |
| Contract | OpenAPI spec validation, schema drift check |
| Security | MFA bypass attempts, registration token reuse, password reset token replay, rate limit burst across instances (Testcontainers + Redis) |
| Performance | Rate limiter latency with Redis, blocklist lookup overhead per request |
| Architecture | `ArchitectureLayerTest` extended for new packages |

**Coverage gate:** JaCoCo ≥80% per class (existing rule). New classes must meet it.

---

### Tahap 7 — Security Audit & Deployment Readiness (Role: `senior-security-engineer`)

**Input:** Tested code from Tahap 6.
**Output:** Updated `docs/security.md`, `docs/07-DEPLOYMENT.md`, runbook, pentest scope.

| Check | Detail |
|-------|--------|
| Threat model | New threats: MFA secret leakage, registration email interception, reset token brute force, Redis rate-limiter bypass, blocklist DoS via jti flooding |
| Secret management | New secrets: TOTP issuer name, SMTP credentials (deferred), Redis connection string, HIBP API key (if used) |
| Network | Redis must be on internal network only; not exposed publicly |
| Headers | New endpoints inherit CSP/HSTS/X-Frame-Options from `SecurityConfig` |
| Pentest | Extend `docs/10-PENTEST.md` scope to Package B endpoints |
| Deployment | Update `docs/07-DEPLOYMENT.md` § for Redis, SMTP, new env vars |
| Runbook | Incident response for revoked access token, MFA lockout recovery |

---

## 3. New ADRs (Tahap 3 deliverables)

The following ADRs are created as part of this phase:

| ADR | Title | Feature |
|-----|-------|---------|
| `0027` | Multi-Factor Authentication with TOTP | B1 |
| `0028` | Self-registration with email verification | B2 |
| `0029` | Forgot password via email reset token | B3 |
| `0030` | Distributed rate limiting with Redis | B4 |
| `0031` | Access token blocklist for instant revocation | B5 |

Each ADR follows the standard format: title, status, context, decision,
alternatives considered, consequences & trade-offs.

---

## 4. Cross-Phase Role Lock Summary

| Phase | Role | Owns documents | May not edit |
|-------|------|---------------|--------------|
| Tahap 1 | `senior-business-analyst` | `docs/01-PRD.md` | `docs/03`, `docs/04`, `docs/adr/*` |
| Tahap 2 | `senior-ui-ux-designer` | `docs/02-UI-UX-DESIGN.md` | N/A (backend-only) |
| Tahap 3 | `solution-architect` | `docs/03`, `docs/04`, `docs/adr/*`, `docs/WORKLOG.md` | `docs/01` (BA), `docs/06` (QA), `docs/07`/`security.md` (SEC) |
| Tahap 4 | `senior-backend-developer` | Source code, migrations, unit tests | Docs owned by other roles |
| Tahap 5 | `senior-frontend-developer` | N/A | — |
| Tahap 6 | `senior-qa-engineer` | `docs/06-TEST-PLAN.md`, test suites | `docs/03`, `docs/04` (SA) |
| Tahap 7 | `senior-security-engineer` | `docs/security.md`, `docs/07-DEPLOYMENT.md`, runbook, pentest | `docs/03`, `docs/04` (SA) |

---

## 5. Immediate Next Action

Boss approval required on:
1. **Package B scope** (which of B1–B10 to build, and in what order).
2. **ADR drafts** (Tahap 3) before BE implementation begins.
3. **PRD update** (Tahap 1) — BA to write after Boss confirms scope.

Once approved, execution proceeds linearly: Tahap 1 → 3 → 4 → 6 → 7
(Tahap 2 and 5 are N/A for this backend-only service).
