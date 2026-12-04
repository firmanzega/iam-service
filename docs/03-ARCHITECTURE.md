# Architecture Document

> English (technical documentation per `team-workflow` standard).

## 1. Architecture Style

**Clean Architecture / Hexagonal** with strict layer separation:

```
adapter (REST, persistence) -> application (use cases) -> domain (pure business logic)
```

Dependency direction is enforced by `ArchitectureLayerTest`. No framework imports in `domain/`.

## 2. Layer Map

| Layer | Package | Responsibility |
|-------|---------|----------------|
| Domain | `id.osprey.iamservice.domain` | Pure business entities, ports (interfaces), exceptions |
| Application | `id.osprey.iamservice.application` | Use cases, service orchestration |
| Infrastructure | `id.osprey.iamservice.infrastructure` | JPA entities, Spring Data repositories, JDBC adapters |
| Adapter (REST) | `id.osprey.iamservice.adapter.rest` | Controllers, DTOs, exception mapping |
| Config | `id.osprey.iamservice.config` | Security, scheduling, properties, key ring |

## 3. Key Components

### 3.1 Domain

- `domain/auth/Session` — one device login, stable UUID, device label, revoked state, `tenant_id`
- `domain/auth/RefreshToken` — hashed refresh token, session owner, revoked state, `tenant_id`
- `domain/auth/SessionRepository` — port for session storage, tenant-scoped
- `domain/auth/RefreshTokenRepository` — port for refresh token storage, tenant-scoped
- `domain/auth/TokenIssuer` — port for JWT issuance and hashing
- `domain/security/SecurityRejectionStatRepository` — port for 401 rejection aggregate, tenant-scoped
- `domain/user/User`, `domain/user/Role`, `domain/user/UserRepository`, `domain/user/RoleRepository`
- `domain/tenant/Tenant` — organization tenant identity, `tenant_id` internal key
- `domain/tenant/TenantRepository` — port for tenant resolution from external organization ID
- `domain/tenant/TenantContext` — request-scoped holder of current `tenantId`
- `domain/logging/LoggingService` — port for categorized logging: errors, generals, integrations, timers, emails
- `domain/logging/LogCategory` — enum: ERRORS, GENERALS, INTEGRATIONS, TIMERS, EMAILS
- `domain/logging/LogEntry` — structured log entry value object
- `domain/mfa/MfaDevice` — TOTP device per user: secret key, enabled flag, tenant_id (ADR-0027)
- `domain/mfa/MfaRepository` — port for MFA device storage, tenant-scoped (ADR-0027)
- `domain/auth/RegistrationInvite` — email verification invite: token, email, expiresAt, usedAt, tenant_id (ADR-0028)
- `domain/auth/PasswordResetToken` — password reset token: token, userId, expiresAt, usedAt (ADR-0029)
- `domain/auth/RevokedAccessToken` — revoked access token by `jti`: user_id, tenant_id, expiresAt (ADR-0031)
- `domain/auth/RevokedAccessTokenRepository` — port for access token blocklist (ADR-0031)
- `domain/security/RateLimiter` — port for distributed rate limiting check (ADR-0030)

### 3.2 Application

- `application/auth/AuthService` — login, refresh, logout, list sessions, revoke session, revoke all tokens (tenant-scoped)
- `application/auth/SessionCleanupService` — delete revoked/inactive sessions (tenant-scoped)
- `application/auth/RefreshTokenCleanupService` — delete expired refresh tokens (tenant-scoped)
- `application/auth/RefreshTokenReuseService` — revoke all sessions on token reuse, log `REFRESH_TOKEN_REUSE`
- `application/auth/SessionSummary` — DTO for device list response
- `application/audit/AuditService` — audit logging (transactional and independent)
- `application/security/SecurityRejectionStatsService` — record 401 aggregate, cleanup by retention (tenant-scoped)
- `application/security/PasswordPolicy` — password strength rules
- `application/tenant/TenantResolver` — resolves `X-Organization-ID` header to internal `tenantId`, sets `TenantContext`
- `application/logging/LoggingServiceImpl` — implements `LoggingService`, writes to SLF4J/Logback with MDC
- `application/logging/LogMessage` — developer action to send custom general log message
- `application/mfa/MfaService` — TOTP enroll, verify, disable, backup codes (ADR-0027)
- `application/auth/RegistrationService` — self-registration, invite verification (ADR-0028)
- `application/auth/PasswordResetService` — forgot password, reset validation (ADR-0029)
- `application/security/BreachedPasswordChecker` — HIBP k-anonymity password breach check (ADR-0031 related)
- `application/notification/NotificationPort` — port for email/SMS notification channel (ADR-0028, ADR-0029)

### 3.3 Infrastructure

- `infrastructure/persistence/SessionJpaEntity` — JPA entity for `sessions` table, `tenant_id` column
- `infrastructure/persistence/RefreshTokenJpaEntity` — JPA entity for `refresh_tokens` table, `tenant_id` column
- `infrastructure/persistence/TenantJpaEntity` — JPA entity for `tenants` table
- `infrastructure/persistence/SessionPersistenceAdapter` — implements `SessionRepository`, tenant-scoped queries
- `infrastructure/persistence/RefreshTokenPersistenceAdapter` — implements `RefreshTokenRepository`, tenant-scoped queries
- `infrastructure/persistence/TenantPersistenceAdapter` — implements `TenantRepository`
- `infrastructure/persistence/SecurityRejectionStatPersistenceAdapter` — implements `SecurityRejectionStatRepository` via JdbcTemplate, tenant-scoped
- `infrastructure/logging/LoggingAdapter` — SLF4J/Logback adapter, MDC injection of `tenantId` and `traceId`
- `infrastructure/persistence/MfaDeviceJpaEntity` — JPA entity for `mfa_devices` table (ADR-0027)
- `infrastructure/persistence/MfaDevicePersistenceAdapter` — implements `MfaRepository`, tenant-scoped (ADR-0027)
- `infrastructure/persistence/RegistrationInviteJpaEntity` — JPA entity for `registration_invites` table (ADR-0028)
- `infrastructure/persistence/RegistrationInvitePersistenceAdapter` — implements registration invite port (ADR-0028)
- `infrastructure/persistence/PasswordResetTokenJpaEntity` — JPA entity for `password_reset_tokens` table (ADR-0029)
- `infrastructure/persistence/PasswordResetTokenPersistenceAdapter` — implements reset token port (ADR-0029)
- `infrastructure/persistence/RevokedAccessTokenJpaEntity` — JPA entity for `revoked_access_tokens` table (ADR-0031)
- `infrastructure/persistence/RevokedAccessTokenPersistenceAdapter` — implements `RevokedAccessTokenRepository` (ADR-0031)
- `infrastructure/rate-limit/RedisRateLimiter` — Redis-backed distributed rate limiter (ADR-0030)
- `infrastructure/security/HibpClient` — HaveIBeenPwned k-anonymity client (breached password check)

### 3.4 REST Adapter

- `adapter/rest/AuthController` — login, refresh, logout, sessions list, revoke session (requires `X-Organization-ID`)
- `adapter/rest/MfaController` — TOTP enroll, verify, disable, backup codes (`/v1/auth/mfa/*`, ADR-0027)
- `adapter/rest/RegistrationController` — self-registration, verify invite (`/v1/auth/register`, `/v1/auth/register/verify`, ADR-0028)
- `adapter/rest/PasswordResetController` — forgot password, reset password (`/v1/auth/forgot-password`, `/v1/auth/reset-password`, ADR-0029)
- `adapter/rest/TokenRevocationController` — revoke own access token (`DELETE /v1/auth/tokens/revoke`, ADR-0031)
- `adapter/rest/WebMapper` — shared web-to-domain translator (actor ID, session ID, pagination, tenant ID)
- `adapter/rest/TenantHeaderFilter` - extracts `X-Organization-ID`, delegates to `TenantResolver`; runs BEFORE `BearerTokenAuthenticationFilter` (unified `ErrorResponse`; missing/unknown rejections recorded via `SecurityEventRecorder`)
- `adapter/rest/TenantBindingFilter` - runs AFTER `BearerTokenAuthenticationFilter`; rejects an authenticated request with 401 when the JWT `tenant_id` claim differs from the resolved header tenant (ADR-0019). Exempt: `/v1/auth/login`, `/v1/auth/refresh`
- `adapter/rest/RevokedAccessTokenFilter` — checks access token `jti` against blocklist before Bearer validation, returns 401 `token_revoked` on match (ADR-0031)
- `adapter/rest/RateLimitFilter` — now delegates to `RedisRateLimiter` for distributed rate limiting (ADR-0030)

### 3.5 Config

- `config/SecurityConfig` — filter chain, permit `/v1/auth/login`, `/v1/auth/refresh`, `/actuator/health`, `/actuator/prometheus`
- `config/RestAuthenticationEntryPoint` — 401 handling, reason classification, WARN log + metric
- `config/RestAccessDeniedHandler` — 403 handling, audit `ACCESS_DENIED`, WARN log + metric
- `config/SecurityEventRecorder` — records security events to log, metric, and audit
- `config/JwtKeyRing` - key rotation with `kid`, current + previous key; decoder enforces issuer, timestamps and `token_type=access` claim (rejects a refresh token used as Bearer)
- `config/IamProperties` — all `iam.*` configuration properties
- `config/SessionCleanupJob`, `config/RefreshTokenCleanupJob`, `config/SecurityRejectionStatsCleanupJob` — scheduled tasks (tenant-scoped)
- `config/LoggingConfig` — Logback appenders, MDC pattern, structured output
- `config/RedisConfig` — Redis connection factory for distributed rate limiting (ADR-0030)

## 4. Security Controls

- JWT HS256, access TTL 15 min, refresh TTL 7 days
- Refresh tokens stored as SHA-256 hash
- `kid` = first 8 bytes of SHA-256 of key, hex
- `JWT_SECRET_PREVIOUS` accepted during key rotation
- CSRF disabled (stateless bearer token)
- CORS explicit origins, no wildcard
- HSTS, frame-ancestors 'none', CSP for Swagger UI (dev only)
- Rate limit per IP on auth endpoints, account lock after 5 failures
- **Rate limiting distributed via Redis** (ADR-0030): shared counter across instances; fail-open on Redis outage
- **Access token blocklist** (ADR-0031): `revoked_access_tokens` table checked via `RevokedAccessTokenFilter` before Bearer validation; 401 `token_revoked` on match
- **MFA (TOTP)** (ADR-0027): optional per-user second factor; backup codes single-use; login challenge step when enabled
- **Self-registration with email verification** (ADR-0028): public `/v1/auth/register`; invite token expires 24h; rate-limited
- **Forgot password via email** (ADR-0029): public `/v1/auth/forgot-password`; reset token expires 1h, single-use; all sessions revoked on reset; generic response prevents email enumeration
- 401 not written to audit_logs (avoid flood); 403 written to audit_logs

## 5. Non-Functional Requirements

| NFR | Value |
|-----|-------|
| Test coverage | ≥ 80% line per class (JaCoCo) |
| Checkstyle | 0 violations |
| SpotBugs | Medium threshold, per-class exclusions |
| SBOM | CycloneDX 1.6 JSON on `verify` |
| Docker | Multi-stage, JRE 21, user 10001:10001, prod profile |
| Scheduling pool | 4 threads (4 cleanup tasks) |
| Rate limiting | Distributed via Redis; fail-open on Redis outage (ADR-0030) |
| MFA | TOTP per RFC 6238, optional per user, backup codes single-use (ADR-0027) |
| Access token revocation | Blocklist checked per request; cached ≤30s; cleanup hourly (ADR-0031) |
| Registration / password reset | Public endpoints rate-limited; email tokens expire 24h / 1h (ADR-0028, ADR-0029) |

## 6. Multi-tenancy

### 6.1 Design

Internal implementation uses `tenant_id` (consistent across code, database, domain).
External API contract uses `X-Organization-ID` header for business-friendly terminology.

A `TenantResolver` extracts `X-Organization-ID` from the request header, resolves it to
an internal `tenantId` via `TenantRepository`, and stores it in request-scoped
`TenantContext`. All repository queries for core tables (`users`, `roles`,
`sessions`, `refresh_tokens`, `audit_logs`, `security_rejection_stats`) are filtered
by `WHERE tenant_id = :currentTenantId`.

**Identity is tenant-scoped (ADR-0018, 2026-11-14):** `users.username` and
`users.email` are unique **per tenant** — `UNIQUE(tenant_id, username)` and
`UNIQUE(tenant_id, email)`. Login lookups match within the resolved tenant; a
request without a known organization cannot authenticate.

Role master rows (`ADMIN`, `AUDITOR`, `USER`, `MANAGER`, `OPS`) remain global (no `tenant_id`) to avoid
replication. Tenant-specific roles can be added later if required.

### 6.2 Diagram (C4 Level 2 — Container)

```mermaid
C4Container
  title System Context — Multi-tenancy
  Person(admin, "Admin", "Manages users and roles within an organization")
  Person(clientApp, "Client Application", "Calls /v1 API on behalf of an organization")
  System_Boundary(c1, "iam-service") {
    Container(api, "REST API", "Spring MVC", "Handles /v1 requests")
    Container(resolver, "TenantResolver", "Java Filter", "Extracts X-Organization-ID, sets TenantContext")
    Container(context, "TenantContext", "Request-scoped", "Holds current tenantId")
    Container(db, "PostgreSQL 16", "Relational DB", "Shared schema, tenant_id column on core tables")
  }
  System_Ext(idp, "External IdP", "Optional future SAML/OIDC")

  Rel(clientApp, api, "HTTP/JSON + X-Organization-ID", "HTTPS")
  Rel(api, resolver, "Request", "Internal")
  Rel(resolver, context, "Set tenantId", "Internal")
  Rel(context, db, "WHERE tenant_id = ?", "JDBC")
  Rel(api, db, "Tenant-scoped queries", "JDBC")
```

### 6.3 Security implications

- `X-Organization-ID` **required** on every tenant-aware endpoint, **including**
  `/v1/auth/login` and `/v1/auth/refresh` (ADR-0018). Missing or unknown organization →
  `401 Unauthorized` on every path (Boss ruling 2026-11-14, BUG-TENANT-001: reject,
  never fall back to `org-default`; unified to 401 on 2026-11-14). The missing-vs-unknown
  distinction is carried by the error body, not the status code.
- **Token-vs-tenant binding (ADR-0019, 2026-11-16):** on every authenticated request except `/v1/auth/login` and `/v1/auth/refresh`, the JWT `tenant_id` claim must equal the resolved header tenant, otherwise 401 with `tenant_mismatch` recorded by `SecurityEventRecorder`. The claim has been issued since v1.0.x, so no token re-issue is required. Refresh remains anchored to the stored token tenant (ADR-0018 point 6) and is exempt from the binding.
- Tenant-scoped identity means `admin` in `org-a` and `admin` in `org-b` are distinct
  accounts with distinct credential sets; a shared global username is not permitted.
- Tenant A cannot access Tenant B data; enforced at repository layer, tested via integration tests

## 7. Structured Logging

### 7.1 Design

Logging is implemented via existing SLF4J/Logback (no new dependency). A `LoggingService`
domain port defines five categories:

| Category | Purpose | Status |
|----------|---------|--------|
| `errors` | Unhandled exceptions, system errors, custom error messages | Implemented |
| `generals` | General messages, custom `LogMessage` action from developers | Implemented |
| `integrations` | External REST API request/response, inbound and outbound | Implemented |
| `timers` | Background job execution: started, success, failed, timeout | Implemented |
| `emails` | SMTP send status: success, failure, trouble | Scaffold only (deferred) |

As of ADR-0024, console output is **ECS JSON** configured by
`logging.structured.format.console: ecs`. Spring Boot 4.1.2 metadata was verified
locally; no new dependency is required. Every request carries `requestId` (UUID)
and tenant-aware paths carry the internal `tenant_id` as `tenantId` in MDC; entries
written through `LoggingService` also carry `logCategory` and, when tracing is
enabled, `traceId`/`spanId`. All MDC keys are cleared in `finally` blocks.
Tracing sampling remains `0.0` and the OTLP collector is out of scope for this CR.
Log retention is operator-managed outside the application.

### 7.3 Audit Write-Freeze (ADR-0025)

A runtime `MaintenanceState` (initialized from `iam.maintenance.audit-freeze`,
default `false`) can be toggled by OPS via `/internal/maintenance/**`. While
frozen, **every request is denied with 503** except the explicit allowlist:
`GET /actuator/health` and `/internal/maintenance/**` (the toggle itself).
The rule is default-deny, so `/v2/**` and future endpoints are covered without
code changes.

Three layers prevent any new `audit_logs` row during the freeze:
1. `AuditWriteFreezeFilter` rejects before security/controller execution.
2. `AuditService` throws `AuditSuppressedException` in both `record()` and
   `recordIndependently()`.
3. `SecurityEventRecorder` skips `ACCESS_DENIED` persistence for the internal
   toggle path, recording `iam.maintenance.denied` instead.

Toggle actions are written to application logs and metrics, never to
`audit_logs`. The internal endpoint is documented in `07-DEPLOYMENT.md`, not in
`04-API-SPEC.yaml`.

### 7.2 Diagram (C4 Level 2 — Container)

```mermaid
C4Container
  title System Context — Structured Logging
  Person(dev, "Developer", "Sends custom LogMessage")
  System_Boundary(c1, "iam-service") {
    Container(api, "REST API", "Spring MVC", "Application entry point")
    Container(logger, "LoggingService", "SLF4J/Logback", "Categorized structured logging")
    Container(file, "Log file / stdout", "File", "Rotated by operator")
  }
  System_Ext(aggregator, "Log aggregator", "ELK / Loki / CloudWatch (future)")

  Rel(dev, api, "LogMessage action", "Internal")
  Rel(api, logger, "Log by category", "Internal")
  Rel(logger, file, "Write structured log", "File append")
  Rel(file, aggregator, "Ship logs (future)", "HTTP/syslog (not yet)")
```

### 7.4 Audit Correlation (ADR-0026)

`LoggingService` injects `requestId` into MDC on every request. ADR-0026 adds
`audit_logs.request_id` (nullable for historical rows, indexed) so a business
audit row can be joined exactly to the operational log line. The column is part
of `audit_log_hash_v2`; `AuditChainVerifier.hashOf()` must use the identical
payload. A one-time backfill recalculates `prev_hash`/`entry_hash` for all rows
under the ADR-0025 freeze window, and `GET /v1/audit-logs` gains an additive
nullable `requestId` field.

## 8. Non-Functional Requirements

| NFR | Value | Status |
|-----|-------|--------|
| Test coverage | ≥ 80% line per class (JaCoCo) | Existing |
| Checkstyle | 0 violations | Existing |
| SpotBugs | Medium threshold, per-class exclusions | Existing |
| SBOM | CycloneDX 1.6 JSON on `verify` | Existing |
| Docker | Multi-stage, JRE 21, user 10001:10001, prod profile | Existing |
| Scheduling pool | 4 threads (4 cleanup tasks) | Existing |
| Tenant isolation | Repository-enforced `tenant_id` filter | Adopted (ADR-0016) |
| Logging categories | 5 categories: errors, generals, integrations, timers, emails | Adopted (ADR-0017) |
| Logging output | Self-managed stdout/file, structured | Adopted |
| Tenant-scoped identity | `UNIQUE(tenant_id, username)` and `UNIQUE(tenant_id, email)`; required `X-Organization-ID` on `/v1/auth/login` + `/v1/auth/refresh` | Adopted (ADR-0018) |
| Token-vs-tenant binding | JWT `tenant_id` claim must equal the resolved header tenant on all authenticated endpoints except login/refresh; 401 + `tenant_mismatch` on mismatch; `token_type=access` enforced by decoder | Adopted (ADR-0019, 2026-11-16) |
| Audit verify role | `GET /v1/audit-logs/verify` restricted to the OPS role (V12 seeds it unassigned) | Adopted (2026-11-16) |

## 9. Known Limits

| Limit | Status | Resolution |
|-------|--------|------------|
| Rate limit is per instance | **Addressed in Package B** | Redis-backed distributed rate limiting (ADR-0030) |
| Access tokens not revocable directly | **Addressed in Package B** | Blocklist via `revoked_access_tokens` (ADR-0031) |
| No WORM / append-only external audit storage | Open | Deferred; see `docs/security.md` §2 |
| No SAML/OIDC | Open | Deferred to future phase (B7) |
| No self-registration | **Addressed in Package B** | Public `/v1/auth/register` with email verification (ADR-0028) |
| Multi-tenancy is logical isolation | Accepted | `tenant_id` column; mitigated by tenant-scoped repository tests |
| Logging is local per instance | Accepted | No central aggregator yet |
| Email logging category is scaffold only | **Addressed in Package B** | `NotificationPort` defined; SMTP implementation deferred (ADR-0028, ADR-0029) |
| `MANAGER` is inert label | Accepted | Retained for backward compatibility (ADR-0023) |

## 9.1 Package B — New Components Summary

Package B adds the following capabilities on top of Package A:

| Capability | ADR | New DB tables | New endpoints |
|------------|-----|---------------|---------------|
| MFA (TOTP) | 0027 | `mfa_devices`, `mfa_backup_codes` | `POST/GET/DELETE /v1/auth/mfa/*` |
| Self-registration | 0028 | `registration_invites` | `POST /v1/auth/register`, `GET /v1/auth/register/verify` |
| Forgot password | 0029 | `password_reset_tokens` | `POST /v1/auth/forgot-password`, `POST /v1/auth/reset-password` |
| Distributed rate limiting | 0030 | None (Redis keys) | None (filter change) |
| Access token blocklist | 0031 | `revoked_access_tokens` | `DELETE /v1/auth/tokens/revoke`, `DELETE /v1/admin/users/{id}/tokens/revoke` |

All new tables carry `tenant_id` and are queried with `WHERE tenant_id = :currentTenantId`, preserving tenant isolation.

## 10. Tenant Provisioning (Phase 1)

> Contract in ADR-0023. Phase 2 self-service is explicitly out of scope.

### 10.1 Components

| Component | Layer | Responsibility |
|-----------|-------|----------------|
| `TenantController` | REST adapter | `POST /v1/tenants`, `POST /v1/tenants/{organizationId}/bootstrap-admin`, `GET /v1/tenants/current` |
| `TenantProvisioningService` | Application | Idempotent tenant creation, first ADMIN bootstrap, audit emission |
| `TenantRepository.findById` | Domain port | Resolve the caller's tenant for `GET /v1/tenants/current` |
| `UserRepository.findFirstAdminByTenant` | Domain port | Idempotency check for bootstrap |
| `UserService.createInTenant` | Application | Create a user with an explicit tenant id, bypassing `TenantContext` replacement |
| `SpringDataTenantRepository` | Infrastructure | Spring Data access to `tenants` |
| `SpringDataUserRepository.findFirstByTenantIdAndRolesName` | Infrastructure | Locate the existing ADMIN of a tenant |

No Flyway migration is added: `tenants`, `users`, `user_roles`, and `audit_logs`
already exist (ADR-0001).

### 10.2 Authorization and tenant binding

- Provisioning paths are `hasRole("OPS")`. `ADMIN`, `AUDITOR`, and `USER`
  receive `403`.
- `/v1/tenants` is added to `TenantHeaderFilter` required paths: OPS sends its
  own organization header, and ADR-0019 binding still applies. The target
  organization is a body/path value, never a header override.
- The internal `tenant_id` is never returned; clients use `X-Organization-ID`.

### 10.3 Data flow

```mermaid
sequenceDiagram
  participant O as OPS operator
  participant C as TenantController
  participant P as TenantProvisioningService
  participant R as TenantRepository
  participant U as UserRepository
  participant A as AuditService
  O->>C: POST /v1/tenants (own X-Organization-ID)
  C->>P: organizationId, name, actor
  P->>R: findByOrganizationId
  alt not found
    P->>R: save(Tenant)
  end
  P->>A: recordIndependently(TENANT_PROVISIONED, actor, organizationId)
  O->>C: POST /v1/tenants/{organizationId}/bootstrap-admin
  C->>P: username, email, password, actor
  P->>R: findByOrganizationId -> tenantId
  P->>U: findFirstAdminByTenant(tenantId)
  alt no ADMIN yet
    P->>U: save(User with ADMIN role, explicit tenantId)
  end
  P->>A: record(TENANT_PROVISIONED, actor, adminId) - joins bootstrap transaction
```

### 10.4 Failure modes

| Failure | Behavior |
|---------|----------|
| Duplicate `organizationId` with same name | `200` with existing row, no write |
| Duplicate `organizationId` with different name | `409` |
| Unknown `organizationId` on bootstrap | `404` |
| Weak bootstrap password | `400` from `PasswordPolicy` |
| Audit write fails on tenant create | `REQUIRES_NEW` keeps the record independent of the create transaction |
| Audit write fails on bootstrap | `record()` joins the transaction; an independent write would deadlock against the parent's own audit-row lock |

