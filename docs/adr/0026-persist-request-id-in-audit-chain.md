# ADR-0026: Persist requestId in audit_logs and include it in the hash chain

- **Status**: Accepted (2026-11-25)
- **Date**: 2026-11-25
- **Decided by**: Boss, `solution-architect` skill
- **Related**: CR-2 (called CR-2 in ADR-0025), ADR-0024 (structured logging), ADR-0025 (write-freeze), `03-ARCHITECTURE.md` §7, `04-API-SPEC.yaml` (`AuditLogResponse`)

## Context

`LoggingAdapter` already places `requestId` into MDC on every request, but
`audit_logs` has no correlation column. Linking a business audit row to the
operational log of the same request currently relies on `actorUserId` plus
`createdAt`, which is ambiguous when one actor sends several concurrent
requests. The hash chain already covers `action`, `actor`, `target`, `details`,
and time, but not the correlation id itself.

A future audit review needs to jump from an audit row to the exact log line,
with tamper evidence for the correlation id.

## Decision criteria

| Criterion | Weight |
|-----------|--------|
| Correlation is exact and tamper-evident | High |
| Existing verified chain remains valid after migration | High |
| No new dependency and no breaking API change | High |
| Maintenance window stays short and uses the existing freeze flag | Medium |

## Alternatives considered

| Alternative | Pros | Cons | Verdict |
|-------------|------|------|---------|
| **A. Column + include in hash + backfill** | Exact, tamper-evident correlation | Requires one full hash recalculation and a maintenance window | **Adopted** |
| B. Column only, hash unchanged | Cheap, no backfill | `request_id` could be edited silently without `verify` noticing | Rejected |
| C. Correlate by actor + timestamp only | Zero change | Ambiguous under concurrency; no exact join | Rejected |
| D. Add a separate correlation table | Keeps audit_logs narrow | More joins, more schema, no better guarantee than A | Rejected |

## Decision

1. Add `audit_logs.request_id VARCHAR(36)` (nullable for historical rows) and
   index it.
2. Introduce `audit_log_hash_v2` whose payload appends
   `| COALESCE(p_request_id, '')` after `details`. The Java
   `AuditChainVerifier.hashOf()` must produce the identical payload.
3. Update `audit_logs_assign_hash()` trigger to call v2 and persist `NEW.request_id`.
4. Backfill all existing rows in one sequential pass ordered by `id`, setting
   `prev_hash` and `entry_hash` with v2. Old rows have `request_id = NULL` and
   are hashed with an empty string — intentional and stable.
5. `AuditService` reads `MDC.get("requestId")` when writing a row; missing
   values stay `null`.
6. `AuditLogResponse` gains an additive nullable `requestId` field;
   `04-API-SPEC.yaml` is updated accordingly.
7. Deployment uses the ADR-0025 freeze: freeze ON -> V13 -> `/verify` must
   return `valid=true` -> freeze OFF.

## Consequences

**Positive**
- Audit row and operational log line share one exact id.
- Editing `request_id` is detected as `HASH_MISMATCH`.
- API change is additive; existing clients are unaffected.

**Negative / accepted**
- One migration recalculates every hash; a maintenance window is required.
- Rollback is only possible from a database backup taken before V13.
- Java and SQL hash formulas must stay in lockstep; enforced by a test.

## Failure modes

| Condition | Behavior |
|-----------|----------|
| Java payload differs from SQL | Test fails; migration must not be applied |
| Backfill interrupted | Keep freeze on, restore backup, retry |
| `MDC.get("requestId")` null | Column stays null, hash uses empty string |
| `/verify` false after migration | Do not unfreeze; restore backup |

## Trigger for review

Revisit when another hash payload field is proposed (bundle into one backfill),
when audit volume makes backfill duration unacceptable, or when a log
aggregator replaces the stdout correlation workflow.

## Status verification

Design accepted; no code or migration executed in this stage. Implementation
and QA verification are scheduled for Stages 4 and 6.
