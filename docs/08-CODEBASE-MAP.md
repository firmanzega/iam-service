# Codebase Map

> English (technical documentation per `team-workflow` standard).

## 1. Overview

```
src/main/java/id/osprey/iamservice/
├── IamServiceApplication.java      entry point, @ConfigurationPropertiesScan, @EnableScheduling
├── domain/                         pure business rules (no framework imports)
├── application/                    use case orchestration
├── infrastructure/                 adapters to framework and database
├── adapter/rest/                   HTTP layer
└── config/                         framework configuration
```

Dependency direction: `adapter` → `application` → `domain`. Reverse dependency is forbidden and enforced by `ArchitectureLayerTest`.

## 2. Domain Layer

| File | Role |
|------|------|
| `domain/auth/Session.java` | One device session. Stable ID, optional device label, last seen, revoked state |
| `domain/auth/RefreshToken.java` | Refresh token with revocation state and session owner |
| `domain/auth/SessionRepository.java` | **Port** for session storage, active session lookup, bulk revocation, cleanup |
| `domain/auth/RefreshTokenRepository.java` | **Port** for refresh token storage |
| `domain/auth/TokenIssuer.java` | **Port** for token issuance and hash calculation |
| `domain/security/SecurityRejectionStatRepository.java` | **Port** for 401 rejection aggregate per minute, plus retention cleanup |
| `domain/user/User.java` | User entity |
| `domain/user/Role.java` | Role entity |
| `domain/user/UserRepository.java` | **Port** for user storage |
| `domain/user/RoleRepository.java` | **Port** for role storage |
| `domain/shared/PaginationRequest.java` | Pagination request value object |
| `domain/shared/SortSpec.java` | Sort direction value object |
| `domain/shared/DomainException.java` | Domain exception with category, mapped to HTTP status in adapter |
| `domain/mfa/MfaDevice.java` | TOTP MFA device per user: secret key, enabled flag, backup code hashes |
| `domain/mfa/MfaRepository.java` | **Port** for MFA device storage, tenant-scoped |
| `domain/auth/RegistrationInvite.java` | Self-registration invite: token, email, password hash, expiresAt, usedAt |
| `domain/auth/RegistrationInviteRepository.java` | **Port** for invite storage, single-use, tenant-scoped |
| `domain/auth/PasswordResetToken.java` | Password reset token: token, userId, expiresAt, usedAt |
| `domain/auth/PasswordResetTokenRepository.java` | **Port** for reset token storage, single-use, tenant-scoped |
| `domain/auth/RevokedAccessToken.java` | Revoked access token entry keyed by JWT `jti` |
| `domain/auth/RevokedAccessTokenRepository.java` | **Port** for access token blocklist, tenant-scoped |
| `domain/security/RateLimiter.java` | **Port** for distributed rate limiting check-and-increment |

## 3. Application Layer

| File | Role |
|------|------|
| `application/auth/AuthService.java` | Use case: login with device session, refresh, logout one session, list sessions, revoke one session, revoke all tokens. Implements `TokenRevocationService` |
| `application/auth/SessionCleanupService.java` | Deletes revoked or inactive sessions (older than refresh token TTL) |
| `application/auth/RefreshTokenCleanupService.java` | Deletes expired refresh tokens |
| `application/auth/RefreshTokenReuseService.java` | Revokes all sessions and logs `REFRESH_TOKEN_REUSE` in separate transaction when revoked token is reused |
| `application/auth/SessionSummary.java` | Session summary for device list, including caller's session flag |
| `application/auth/LoginAttemptService.java` | Records login failures in separate transaction |
| `application/auth/TokenPair.java` | Login result: access + refresh token pair |
| `application/role/RoleService.java` | Use case: list, create, delete roles |
| `application/audit/AuditService.java` | Audit logging. `record` joins transaction, `recordIndependently` uses separate transaction, `findAll` reads paginated audit log. Both writes fail fast during maintenance freeze (ADR-0025) |
| `application/audit/AuditSuppressedException.java` | Internal exception for an audit write attempted during freeze; swallowed by `SecurityEventRecorder` |
| `application/maintenance/MaintenanceState.java` | Single runtime source of truth for audit freeze, initialized from `iam.maintenance.audit-freeze` |
| `application/maintenance/MaintenanceStatus.java` | Immutable status snapshot for the internal toggle |
| `application/security/PasswordPolicy.java` | Password strength rules |
| `application/security/SecurityRejectionStatsService.java` | Records 401 rejection aggregate per minute in separate transaction, deletes aggregates past retention |
| `application/tenant/TenantResolver.java` | Resolves `X-Organization-ID` to internal `tenant_id`, sets `TenantContext`; returns `RESOLVED`/`MISSING`/`UNKNOWN` so the filter can reject unknown organizations (BUG-TENANT-001) |
| `application/user/UserService.java` | Use case: user management + role replacement. `replaceRoles` rejects API assignment of restricted roles (`OPS`, cross-tenant capability — operator path only, docs/07-DEPLOYMENT §13.1) and rejects self role changes (caller editing own roles). `createInTenant` is the explicit-tenant variant used by provisioning |
| `application/tenant/TenantProvisioningService.java` | Phase 1 provisioning (ADR-0020/0023): idempotent tenant create, first ADMIN bootstrap, `TENANT_PROVISIONED` audit via `recordIndependently` |
| `application/tenant/ProvisionedTenant.java` | Result record: tenant + whether this call created it |
| `application/tenant/ProvisionedAdmin.java` | Result record: admin + whether this call created the account |
| `application/mfa/MfaService.java` | Use case: TOTP enroll, verify, disable, backup codes, login code verification |
| `application/auth/RegistrationService.java` | Use case: self-registration, invite creation, email verification, account activation |
| `application/auth/PasswordResetService.java` | Use case: forgot-password request, token validation, password reset, session revocation |
| `application/notification/NotificationPort.java` | **Port** for email/SMS notification channel (SMTP implementation deferred) |

## 4. Infrastructure Layer

| File | Role |
|------|------|
| `infrastructure/persistence/SessionJpaEntity.java` | JPA entity for `sessions` table |
| `infrastructure/persistence/RefreshTokenJpaEntity.java` | JPA entity for `refresh_tokens` table, including `session_id` column |
| `infrastructure/persistence/AuditLogJpaEntity.java` | JPA entity for `audit_logs` table, including hash column written by database trigger |
| `infrastructure/persistence/SpringDataUserRepository.java` | Spring Data repository for users; `findByUsernameOrEmail` is an explicit `@Query` with a mandatory `tenantId` predicate (derived query silently ignored the tenant parameter); `findFirstByTenantIdAndRolesName` supports idempotent ADMIN bootstrap |
| `infrastructure/persistence/SpringDataRoleRepository.java` | Spring Data repository for roles |
| `infrastructure/persistence/SpringDataRefreshTokenRepository.java` | Spring Data repository for refresh tokens, including bulk delete expired and bulk revoke via single `UPDATE` |
| `infrastructure/persistence/SpringDataSessionRepository.java` | Spring Data repository for sessions, including active session lookup, bulk revocation, delete inactive sessions |
| `infrastructure/persistence/SpringDataAuditLogRepository.java` | Spring Data repository for audit logs |
| `infrastructure/persistence/UserPersistenceAdapter.java` | Implements `UserRepository` |
| `infrastructure/persistence/RolePersistenceAdapter.java` | Implements `RoleRepository` |
| `infrastructure/persistence/RefreshTokenPersistenceAdapter.java` | Implements `RefreshTokenRepository` |
| `infrastructure/persistence/SessionPersistenceAdapter.java` | Implements `SessionRepository` |
| `infrastructure/persistence/SecurityRejectionStatPersistenceAdapter.java` | Implements `SecurityRejectionStatRepository` via `JdbcTemplate` and a single-statement `ON CONFLICT` upsert (arbiter: `UNIQUE(tenant_id, window_start, http_method, reason)`, V11) |
| `infrastructure/persistence/AuditLogPersistenceAdapter.java` | Implements `AuditLogRepository`, including full read for hash chain verification |
| `infrastructure/persistence/MfaDeviceJpaEntity.java` | JPA entity for `mfa_devices` table |
| `infrastructure/persistence/SpringDataMfaRepository.java` | Spring Data repository for MFA devices |
| `infrastructure/persistence/MfaDevicePersistenceAdapter.java` | Implements `MfaRepository` |
| `infrastructure/persistence/RegistrationInviteJpaEntity.java` | JPA entity for `registration_invites` table |
| `infrastructure/persistence/SpringDataRegistrationInviteRepository.java` | Spring Data repository for registration invites |
| `infrastructure/persistence/RegistrationInvitePersistenceAdapter.java` | Implements `RegistrationInviteRepository` |
| `infrastructure/persistence/PasswordResetTokenJpaEntity.java` | JPA entity for `password_reset_tokens` table |
| `infrastructure/persistence/SpringDataPasswordResetTokenRepository.java` | Spring Data repository for reset tokens |
| `infrastructure/persistence/PasswordResetTokenPersistenceAdapter.java` | Implements `PasswordResetTokenRepository` |
| `infrastructure/persistence/RevokedAccessTokenJpaEntity.java` | JPA entity for `revoked_access_tokens` table |
| `infrastructure/persistence/SpringDataRevokedAccessTokenRepository.java` | Spring Data repository for revoked access tokens |
| `infrastructure/persistence/RevokedAccessTokenPersistenceAdapter.java` | Implements `RevokedAccessTokenRepository` |
| `infrastructure/rate-limit/RedisRateLimiter.java` | Redis-backed distributed rate limiter (Lua script atomic INCR+EXPIRE) |
| `infrastructure/notification/SmtpNotificationAdapter.java` | Log-only email channel (SMTP/SendGrid implementation deferred) |

## 5. REST Adapter Layer

| File | Role |
|------|------|
| `adapter/rest/AuthController.java` | Endpoints: login, refresh, logout, list sessions, revoke one session |
| `adapter/rest/RoleController.java` | Endpoints: roles; read requires ADMIN/AUDITOR/OPS, create/delete require OPS (role catalog is global) |
| `adapter/rest/TenantController.java` | Endpoints: `POST /v1/tenants`, `POST /v1/tenants/{organizationId}/bootstrap-admin` (OPS-only), `GET /v1/tenants/current` (authenticated) |
| `adapter/rest/AuditController.java` | Endpoints: audit logs, hash chain integrity check |
| `adapter/rest/WebMapper.java` | Shared web-to-domain translator: actor ID, session ID, pagination request |
| `adapter/rest/TenantHeaderFilter.java` | Enforces `X-Organization-ID` before the chain: missing or unknown organization → 401 on every tenant-aware path (ADR-0018, BUG-TENANT-001; unified 2026-11-14). Also seeds MDC `requestId` and `tenantId`, cleared in `finally` (ADR-0024) |
| `adapter/rest/AuditWriteFreezeFilter.java` | Default-deny 503 for all requests while freeze is active; exempts only `/actuator/health` and `/internal/maintenance/**` (ADR-0025) |
| `adapter/rest/MaintenanceController.java` | OPS-only internal toggle `GET/POST /internal/maintenance`; logs & metrics, never writes `audit_logs` |
| `adapter/rest/dto/MaintenanceRequest.java` | Reason payload for the internal toggle |
| `infrastructure/logging/LoggingAdapter.java` | Writes `LogEntry` through SLF4J; injects MDC `tenantId`, `traceId`, and `logCategory` (ADR-0024) |
| `adapter/rest/dto/CreateTenantRequest.java` | `organizationId` + `name` for tenant provisioning |
| `adapter/rest/dto/BootstrapAdminRequest.java` | First ADMIN credentials for a new tenant |
| `adapter/rest/dto/TenantResponse.java` | Public tenant shape; internal `tenant_id` omitted |
| `adapter/rest/dto/SessionResponse.java` | Shape of one device session returned |
| `adapter/rest/dto/TokenResponse.java` | Shape of token pair returned |
| `adapter/rest/MfaController.java` | Endpoints: `POST/GET /v1/auth/mfa/enroll`, `/verify`, `/disable`, `/backup-codes` |
| `adapter/rest/RegistrationController.java` | Endpoints: `POST /v1/auth/register`, `GET /v1/auth/register/verify` |
| `adapter/rest/PasswordResetController.java` | Endpoints: `POST /v1/auth/forgot-password`, `POST /v1/auth/reset-password` |
| `adapter/rest/TokenRevocationController.java` | Endpoints: `DELETE /v1/auth/tokens/revoke`, `DELETE /v1/admin/users/{id}/tokens/revoke` |
| `adapter/rest/RevokedAccessTokenFilter.java` | Checks JWT `jti` against blocklist before Bearer validation (ADR-0031) |
| `adapter/rest/dto/MfaEnrollResponse.java` | MFA enrollment: secret, provisioning URI, backup codes |
| `adapter/rest/dto/MfaVerifyRequest.java` | TOTP 6-digit code verification request |
| `adapter/rest/dto/MfaVerifyResponse.java` | MFA verification result (+ tokens on login challenge) |
| `adapter/rest/dto/MfaDisableRequest.java` | MFA disable: current password confirmation |
| `adapter/rest/dto/MfaBackupCodeResponse.java` | Backup code metadata: total, remaining, used |
| `adapter/rest/dto/RegisterRequest.java` | Self-registration: username, email, password |
| `adapter/rest/dto/RegisterResponse.java` | Registration result: status, message, expiresInHours |
| `adapter/rest/dto/ForgotPasswordRequest.java` | Forgot password: email, organizationId |
| `adapter/rest/dto/ForgotPasswordResponse.java` | Forgot password result: status, message |
| `adapter/rest/dto/ResetPasswordWithTokenRequest.java` | Reset password: token, newPassword |
| `adapter/rest/dto/TokenRevokeResponse.java` | Token revocation result: revoked |

## 6. Config Layer

| File | Role |
|------|------|
| `config/IamProperties.java` | `SessionCleanup`, `SecurityRejectionStats`, and all `iam.*` properties |
| `config/SecurityConfig.java` | Security filter chain, `/actuator/prometheus` permit, CORS; `GET /v1/roles/**` → `hasAnyRole("ADMIN","AUDITOR","OPS")`; `POST/DELETE /v1/roles/**` → `hasRole("OPS")`; `POST /v1/tenants/**` → `hasRole("OPS")`, `GET /v1/tenants/current` → `authenticated()`; `/internal/maintenance/**` → `hasRole("OPS")`; `AuditWriteFreezeFilter` placed after `TenantHeaderFilter` |
| `config/RestAuthenticationEntryPoint.java` | 401 response, reason classification, WARN log + metric |
| `config/RestAccessDeniedHandler.java` | 403 response, audit `ACCESS_DENIED`, WARN log + metric |
| `config/SecurityEventRecorder.java` | Security event recording rules: 403 to audit, 401 to log + metric + aggregate. `ACCESS_DENIED` on `/internal/maintenance/**` is suppressed and counted as `iam.maintenance.denied` (ADR-0025) |
| `config/JwtKeyRing.java` | JWT key ring with `kid`, current + previous key |
| `config/TokenClaims.java` | Shared token claim names, e.g. `session_id` |
| `config/SessionCleanupJob.java` | Scheduled cleanup of revoked/inactive sessions |
| `config/RefreshTokenCleanupJob.java` | Scheduled cleanup of expired refresh tokens |
| `config/SecurityRejectionStatsCleanupJob.java` | Scheduled cleanup of 401 aggregates past retention |
| `config/RedisConfig.java` | Redis connection factory for distributed rate limiting |

## 7. Database Migrations

| File | Role |
|------|------|
| `src/main/resources/db/migration/V1__create_schema.sql` | Initial schema |
| `src/main/resources/db/migration/V8__add_sessions_and_rejection_stats.sql` | `sessions` table and `security_rejection_stats` table |
| `src/main/resources/db/migration/V9__add_tenant_id.sql` | `tenant_id` on core tables, `tenants` registry, backfill to `org-default` |
| `src/main/resources/db/migration/V10__tenant_scoped_identity.sql` | Drops global `UNIQUE` on `users.username`/`users.email`, adds `UNIQUE(tenant_id, username)` and `UNIQUE(tenant_id, email)` (ADR-0018) |
| `src/main/resources/db/migration/V11__tenant_scoped_rejection_stats_unique.sql` | Drops the V8 global `uq_security_rejection_stats` (window_start, http_method, reason); adds `UNIQUE(tenant_id, window_start, http_method, reason)` (SEC-STATS-001) |
| `src/main/resources/db/migration/V14__mfa_devices.sql` | `mfa_devices` table for TOTP MFA (ADR-0027) |
| `src/main/resources/db/migration/V16__registration_invites.sql` | `registration_invites` table for self-registration (ADR-0028) |
| `src/main/resources/db/migration/V17__password_reset_tokens.sql` | `password_reset_tokens` table for forgot-password (ADR-0029) |
| `src/main/resources/db/migration/V18__revoked_access_tokens.sql` | `revoked_access_tokens` table for access token blocklist (ADR-0031) |

## 8. Tests

| File | Role |
|------|------|
| `adapter/rest/TenantIsolationIntegrationTest.java` | Cross-tenant isolation via HTTP: sessions per tenant, unknown-organization 401 (BUG-TENANT-001), required `X-Organization-ID` on login/refresh (ADR-0018), tenant-scoped identity uniqueness (V10) |
| `adapter/rest/AuthSecurityIntegrationTest.java` | Authorization matrix via HTTP, password change, account lock, logout, 401 aggregate; includes OPS-not-assignable-via-API, self role-change rejection, and role-catalog OPS-only (POST/DELETE /v1/roles) |
| `adapter/rest/SessionManagementIntegrationTest.java` | Per-device sessions via HTTP: two logins, `current` flag, single-device logout, other-user 404 |
| `adapter/rest/PrometheusEndpointIntegrationTest.java` | Prometheus scrape without token, metric names match alert rules |
| `adapter/rest/WebMapperTest.java` | Session claim parsing, missing/blank/malformed values return null |
| `application/auth/AuthServiceTest.java` | Authentication flow, per-device sessions, token reuse, session revocation |
| `application/auth/SessionCleanupServiceTest.java` | Session cleanup time boundary |
| `application/security/SecurityRejectionStatsServiceTest.java` | Time window truncation and retention boundary |
| `infrastructure/persistence/PersistenceEntityTest.java` | `SessionJpaEntity` maps every column to domain |
| `config/JwtKeyRotationIntegrationTest.java` | Key rotation with `kid`, previous key acceptance |
