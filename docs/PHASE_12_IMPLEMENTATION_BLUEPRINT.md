# Route LMS — Phase 12 Implementation Blueprint
## Master Architecture Audit & Seven-Bonus Engineering Plan (+45 Points)

**Date:** 2026-12-30  
**Repository:** `https://github.com/Mahmoud-Gamal11/Route-Final-Project-LMS`  
**Verified `origin/main` SHA:** `323a0c57e7c382e0de536bb7d706b31fba9a6380` (PR #11 merged)  
**Latest Verified `main` CI Run:** `52317603416` (`completed / success`)  
**Planning Branch:** `docs/phase-12-architecture-blueprint` (PR #12)  
**Authoritative Specification:** *Route LMS — Spring Boot Final Project* (November 27, 2026, 17 pages; Bonus Tasks 1–7, pp. 14–16)

---

## A. Verified Repository Baseline

| Component | Verified State on `main` (`323a0c5`) | Key Phase 12 Audit Findings |
|---|---|---|
| **`lms-service` (:8080)** | Java 21, Spring Boot 3.4.5, Maven, `ojdbc11`, Redis, `jjwt 0.12.6`, `springdoc 2.8.5` | **292/292** tests passing; currently owns `auth`, `user` (`password` column), and JWT issuance |
| **`notification-service` (:8081)** | Java 21, Spring Boot 3.4.5, Maven, `ojdbc11`, `jjwt 0.12.6`, `springdoc 2.8.5` | **9/9** tests passing; validates JWT locally (`userId`, `role`); `NOTIFY.NOTIFICATIONS` stores scalar `user_id` only |
| **Oracle Schemas (`FREEPDB1`)** | `LMS` (11 tables + `COHORT_REPORT_VIEW`), `NOTIFY` (`NOTIFICATIONS`); `ddl-auto=validate` | Local Windows Oracle AI Database 26ai (`23.26.3.0.0`) occupies port `1521` (must never be stopped or modified without permission) |
| **JWT Claims (`JwtService.java`)** | `HS256`, `sub=email`, `userId`, `role`, 60-minute expiration | Missing `fullName` claim required by Bonus 3 (p. 15); expiration must drop to 15 min in Bonus 2 (p. 14) |
| **`Cohort` Entity** | No `@Version` column yet | Requires `version NUMBER(19) DEFAULT 0 NOT NULL` + `@Version` + `OPTIMISTIC_FORCE_INCREMENT` (Bonus 5) |
| **`Submission` Entity** | `score`/`final_score` `NUMBER(12,2)`, `feedback` `CLOB` | Requires nullable `ai_feedback_draft CLOB` column (Bonus 4) |

---

## B. Service & Database Isolation Boundaries

| Service | Internal Port | Database Schema | External Exposure (Prod Compose) | Isolation Rules |
|---|---:|---|---|---|
| **LMS** (`lms-service`) | `8080` | `LMS` | Internal only (via Gateway) | Owns core LMS tables & `cohort_report_view`; passwordless `users` after Phase 12.5 |
| **Notification** (`notification-service`) | `8081` | `NOTIFY` | Internal only (via Gateway) | Owns `notifications` & email delivery log; never queries `LMS` or `AUTH` |
| **Assistant** (`assistant-service`) | `8082` | `ASSISTANT` *(dedicated schema if audit/state persisted; stateless initially)* | Internal only (called by LMS via `X-Internal-Key`) | Never accesses `LMS`, `NOTIFY`, or `AUTH` schemas |
| **Auth** (`auth-service`) | `8083` | `AUTH` | Internal only (via Gateway) | Sole owner of credentials, JWT signing key, `refresh_tokens`, and `user_sync_outbox` |
| **API Gateway** (`api-gateway`) | `8080` (external) | None | **Sole public entry point** | Never routes `/internal/**`; forwards JWT `Authorization` header |

**Non-Negotiable Isolation Rules:**
- Zero cross-schema foreign keys or cross-schema JPA entity relationships.
- No service reads or writes another service's database tables directly.
- All cross-service calls use documented HTTP APIs/events protected by `X-Internal-Key` (never publicly reachable via API Gateway).
- No secrets, passwords, or API keys committed to Git.

---

## C. Detailed Design Specifications for High-Risk Bonus Areas

### C.1 Email Notification Reliability — Crash-Safe Durable Outbox (Phase 12.3 — Bonus 6)
1. **Strict Schema Isolation:** `lms-service` resolves the recipient's email from its own `LMS.USERS` table and passes mandatory `recipientEmail` in every `InternalNotificationEvent` payload (`ENROLLMENT_CONFIRMED`, `SUBMISSION_GRADED`, `CERTIFICATE_ISSUED`). `notification-service` NEVER queries `LMS` or `AUTH` schemas.
2. **Crash-Safe Durable Persistence & Recoverable Lease (`NOTIFY.EMAIL_OUTBOX`):**
   - Inside one local `@Transactional` boundary in `notification-service`, persist BOTH the in-app `NOTIFY.NOTIFICATIONS` row AND a durable `NOTIFY.EMAIL_OUTBOX` row (`id`, `notification_id`, `idempotency_key UNIQUE`, `recipient_email`, `subject`, `body`, `status` [`PENDING`, `PROCESSING`, `SENT`, `FAILED_NEEDS_INTERVENTION`, `SKIPPED_INVALID_EMAIL`], `attempts`, `next_retry_at`, `locked_until`, `locked_by`, `created_at`, `sent_at`, `version`).
   - **Source of Truth:** The durable `NOTIFY.EMAIL_OUTBOX` table is the source of truth for email delivery. `@TransactionalEventListener(AFTER_COMMIT)` may trigger an immediate best-effort dispatch, **but** if the process crashes right after DB commit (before async dispatch starts), pending rows survive restarts and are automatically discovered by a `@Scheduled` background worker.
   - **Crash Recovery After Claim (Lease Expiration):** When a worker claims a row, it executes an atomic `UPDATE` claiming either `status = 'PENDING' AND (next_retry_at IS NULL OR next_retry_at <= :now)` OR an expired lease `status = 'PROCESSING' AND locked_until < :now`, setting `status = 'PROCESSING'`, `locked_by = :workerId`, `locked_until = :now + leaseDuration` (e.g., 60s), and incrementing `version`. If a worker crashes while `status = 'PROCESSING'`, another worker safely reclaims the row once `locked_until` expires — no email can remain permanently stuck in `PROCESSING`.
3. **Missing or Invalid `recipientEmail` Handling:** If `recipientEmail` is null, blank, or fails RFC email format validation, `NOTIFY.NOTIFICATIONS` still persists normally and the outbox row is recorded as `SKIPPED_INVALID_EMAIL` with a structured `WARN` log.
4. **Bounded Retry, Honest At-Least-Once Semantics & Operator Recovery:**
   - Transient SMTP failures (`MailSendException`, connection timeout, 4xx SMTP codes) increment `attempts`, compute exponential backoff (`next_retry_at`, e.g. 2s / 10s / 30s), clear `locked_until`/`locked_by`, and reset status to `PENDING` up to **3 bounded attempts**.
   - Exhausted retries or permanent SMTP errors mark `FAILED_NEEDS_INTERVENTION` with an `ERROR` log containing `notificationId` and `outboxId` (never logging SMTP credentials) so an operator can inspect and replay.
   - **Honest Delivery Semantics (At-Least-Once, NOT Impossible Exactly-Once):** Database `idempotency_key` (`UNIQUE`) prevents duplicate outbox records, atomic lease claims prevent concurrent duplicate sends, and rows marked `SENT` are never intentionally resent. However, **external SMTP delivery under retry is at-least-once**: if SMTP accepts an email and the application crashes *before* committing `status = 'SENT'`, lease expiration and retry will re-attempt delivery and may produce a duplicate email. This residual duplicate-delivery window is explicitly documented; stronger deduplication is optional if a production mail provider supports provider-side idempotency keys.
   - **Failure Isolation:** Email failures never roll back `NOTIFY.NOTIFICATIONS` or the upstream LMS transaction.
5. **MailHog Local Integration:** `docker-compose.yml` adds `mailhog/mailhog` (SMTP `1025`, Web UI `8025`) with `SPRING_MAIL_HOST=mailhog`, `SPRING_MAIL_PORT=1025` for local/Compose inspection.

### C.2 Auth Service Migration Safety & JWT Security (Phase 12.5 & 12.6 — Bonuses 3 & 2)
1. **ID Preservation & Oracle Sequence Reconciliation:**
   - Copy existing `LMS.USERS` rows (`id`, `full_name`, `email`, `password`, `phone`, `role`, `created_at`) into `AUTH.AUTH_USERS` preserving exact `id` values.
   - Reconcile Oracle identity sequence in `AUTH.AUTH_USERS`: `ALTER TABLE auth.auth_users MODIFY id GENERATED BY DEFAULT AS IDENTITY (START WITH LIMIT VALUE);` so newly registered users never collide with migrated IDs.
2. **Pre-Cutover Data Validation & Conflict Handling:**
   - Run pre-migration validation queries checking non-null emails, valid roles (`STUDENT`, `INSTRUCTOR`, `ADMIN`), valid BCrypt password hashes, and zero case-insensitive duplicate emails (`GROUP BY LOWER(email) HAVING COUNT(*) > 1`). Abort migration immediately if any conflict is detected.
3. **Zero-Downtime Password Column Cutover, Verification & Rollback Strategy:**
   - **Strict Rule:** `LMS.USERS.PASSWORD` MUST **NOT** be dropped merely because rows were copied to `AUTH.AUTH_USERS`. Existing LMS password data must remain available until ALL post-cutover verifications succeed.
   - **Mandatory Pre-Drop Verification Gates:**
     1. Migration validation confirms 100% match of user IDs, roles, emails, BCrypt password hashes, and Oracle identity sequence alignment (`START WITH LIMIT VALUE`).
     2. Auth registration and login work post-cutover on `auth-service`.
     3. Both `lms-service` and `notification-service` validate Auth-issued JWTs locally without calling `auth-service`.
     4. Outbox user synchronization (`POST /internal/users`) is verified to recover cleanly after temporary LMS unavailability.
     5. **Rollback is explicitly tested before dropping `LMS.USERS.PASSWORD`.**
   - **Two-Step Cutover:** (Step 1) Make `LMS.USERS.PASSWORD` nullable so passwordless synced rows succeed while legacy hashes stay intact for instant rollback; (Step 2, **only after all 5 gates above pass**) drop `LMS.USERS.PASSWORD` to satisfy the final zero-password-in-LMS requirement.
   - **Rollback:** Before Step 2, rollback simply routes `/api/v1/auth/**` back to `lms-service` with zero data loss. After Step 2, restore from pre-cutover Oracle Data Pump / table export snapshot.
4. **Idempotent User Synchronization (`POST /internal/users`) & Failure Reconciliation:**
   - Protected strictly by `X-Internal-Key` (returns `401` if missing/invalid; unreachable externally via Gateway).
   - Performs idempotent upsert in `LMS.USERS` keyed by `id` (updating `full_name`, `email`, `phone`, `role` if already present; inserting with explicit `id` if absent).
   - **Failure Recovery (Transactional Outbox):** `auth-service` writes `AUTH.AUTH_USERS` + `AUTH.USER_SYNC_OUTBOX(status='PENDING')` in one atomic DB transaction. `@TransactionalEventListener(AFTER_COMMIT)` attempts immediate HTTP sync; if LMS is unreachable, a `@Scheduled` reconciliation worker retries with bounded exponential backoff until `200`/`201`, marking `SYNCED` (or `FAILED_NEEDS_INTERVENTION` after max attempts for operator alert).
5. **JWT Security Architecture:**
   - **Signing Algorithm:** Currently `HS256` (symmetric HMAC-SHA256 via `jjwt 0.12.6` shared `JWT_SECRET`). **Proposed for Phase 12.5:** evaluate upgrading to **`RS256` (asymmetric RSA-2048)** where `auth-service` exclusively holds the private key and publishes/distributes only the public key (or JWKS) to `lms-service` and `notification-service`, eliminating shared-secret blast radius. *(Trade-off: `HS256` is simpler and already implemented; `RS256` enforces strict least-privilege signing ownership. Final selection deferred to Phase 12.5 decision gate.)*
   - **Standard Claims:** `sub` (email), `userId`, `fullName`, `role`, `iss` (`route-lms-auth`), `aud` (`route-lms-api`), `iat`, `nbf` (validated with small clock-skew tolerance, e.g. 30s), `exp` (15 minutes after Bonus 2).
   - **Key Rotation:** Include `kid` (Key ID) JWT header; support concurrent active + previous verification key during rotation overlap window so in-flight 15-minute access tokens remain valid.
   - **Stateless Verification:** `lms-service` and `notification-service` verify signature, `exp`, `nbf`, `iss`, and `aud` locally without storing passwords or calling `auth-service` per request.
   - **Refresh Tokens (Phase 12.6):** 256-bit `SecureRandom` opaque token returned once; `SHA-256(token)` stored in `AUTH.REFRESH_TOKENS` (`expiresAt = now + 7 days`, `revoked = false`); rotated on every `/api/v1/auth/refresh`; replay of a revoked token revokes all user sessions and returns `401`.

### C.3 Testcontainers — Real Infrastructure Verification (Phase 12.1 — Bonus 7)
1. **Oracle Integration Coverage (Phase 12.1 — Existing LMS & Notification Behavior ONLY):**
   - Full `spring.jpa.hibernate.ddl-auto=validate` startup against real Oracle schemas initialized from `database/init/01..04*.sql`.
   - `COHORT_REPORT_VIEW` mapped via `@Immutable` `CohortReportView` + `CohortReportRepository` with `:minEnrollments` and NULL-last ordering.
   - Real Oracle `CLOB` handling (verifying no `ORA-22848` on `CourseRepository` / `CourseService` tag filtering).
   - Real Oracle constraints (`CHECK`, `UNIQUE`, `FK`, `NUMBER(12,2)` precision on `submissions`).
   - Transaction boundaries and rollback verification (e.g. cohort closure rollback leaves DB untouched).
   - Queries whose behavior diverges between H2 and Oracle (NULL ordering, CLOB comparisons, identity sequences).
   - *(Note: Future `Cohort` `@Version` optimistic locking and the 10-thread last-seat concurrency test belong strictly to **Phase 12.2**, reusing the Oracle Testcontainer infrastructure established in Phase 12.1.)*
2. **Redis Integration Coverage (`RedisCacheIntegrationTest`):**
   - Real `redis:7-alpine` container: cache miss → DB load → Redis key `courses::{id}` created; cache hit → 0 SQL queries; eviction on update/lesson/publish/archive; TTL verification & expiration test (short test TTL override); behavior when Redis is stopped/unavailable and recovery once Redis restarts.
3. **Oracle Version Compatibility Policy (CI vs Local 26ai):**
   - **CI Container Version:** `gvenzl/oracle-free:23-slim-faststart` (Oracle Database 23ai Free).
   - **Local Workstation Version:** Oracle AI Database 26ai Free (`23.26.3.0.0`).
   - **What CI Verifies:** Oracle SQL dialect, `ddl-auto=validate`, `CLOB`, `NUMBER(12,2)`, `COHORT_REPORT_VIEW`, `ojdbc11`, and real concurrency locking.
   - **What Still Requires Local 26ai Validation:** Any 26ai-specific driver/server behavior or local pre-existing schema migrations.
   - **Honesty Rule:** Never claim full Oracle compatibility from H2 tests or container boot alone; distinguish H2 unit tests, 23ai Testcontainers CI tests, and local 26ai runtime tests in every report.

### C.4 AI Rate Limiting & Concurrency Control (Phase 12.4 — Bonus 4)
1. **Atomic Per-Student Rate Limiter (`10 questions / hour`):**
   - **Identity Source:** Authenticated `userId` extracted strictly from the validated JWT `SecurityContext` — NEVER from request body, path, or query parameters (changing lesson ID or query params cannot bypass the student's quota).
   - **Atomic Redis Execution:** Execute a single atomic **Redis Lua script** (`INCR key`; if `current == 1` then `EXPIRE key 3600`; return `current`) on key `rate:lesson-ask:{studentId}`. Never use non-atomic `GET`-then-`INCR`.
   - **Threshold Behavior:** Requests 1–10 return `200 OK`; request 11+ returns HTTP `429 Too Many Requests` (`RATE_LIMIT_EXCEEDED`) with remaining window reset info.
   - **Redis Unavailability Policy:** Fail-closed with HTTP `503 SERVICE_UNAVAILABLE` (or explicitly documented bounded in-memory fallback for `test` profile only — **never** silently disable rate limiting in production).
2. **Instructor AI Feedback Concurrency Limit (`max 5 simultaneous` — Enforced Inside `assistant-service`):**
   - **Enforcement Location:** `Semaphore(5)` MUST live **inside `assistant-service`** directly at the AI provider (`ChatClient`) invocation boundary, so every instructor AI feedback-generation request passes through the exact same concurrency limiter (maximum 5 simultaneous AI provider calls per `assistant-service` process). `lms-service` does **not** independently claim to enforce the global AI concurrency limit.
   - **Explicit Single-Instance Deployment Constraint (Option A):** Because a Java `Semaphore(5)` is process-local (not globally distributed), the bonus Docker Compose deployment is explicitly constrained to **exactly one running `assistant-service` instance (`replicas: 1`)**, verified by a deployment acceptance check. *(If horizontal scaling of `assistant-service` is introduced later, replace the process-local semaphore with a Redis-backed distributed concurrency limiter with lease TTL and crash recovery.)*
   - Acquire with bounded timeout (e.g., `tryAcquire(10, TimeUnit.SECONDS)`); excess concurrent requests beyond timeout fail predictably with `503 ASSISTANT_BUSY` rather than exhausting threads.
   - **Guaranteed Release:** `semaphore.release()` executes strictly inside a `finally` block covering normal completion, runtime exception, timeout, and thread interruption/cancellation so a single failed call can never leak a permit or block future requests.
   - **Draft-Only Guarantee:** Persist AI output strictly to `submissions.ai_feedback_draft` (`CLOB`). `score`, `final_score`, `feedback`, and `status` (`SUBMITTED`) MUST remain untouched; only the instructor can finalize grades manually via `PUT /api/v1/submissions/{id}/grade`.

---

## D. Phased Execution Roadmap (12.1 – 12.8)

1. **12.1 — Testcontainers (`COMPLETED`):** Real Oracle 23ai + Redis 7 `@SpringBootTest` in Maven & GitHub Actions for existing `lms-service` and `notification-service`.
2. **12.2 — Last-Seat Protection (`IMPLEMENTED & VERIFIED` — `feature/phase-12.2-last-seat-protection`):** `Cohort.version` (`@Version`, `V3__cohort_optimistic_locking_version.sql`), `EnrollmentTransactionService.enrollOnce` (`OPTIMISTIC_FORCE_INCREMENT`), non-transactional `EnrollmentService.enroll` max-1 retry wrapper, and 10-thread concurrency test (`LastSeatConcurrencyTestcontainersIT`) + `OracleV3MigrationIT` passing on real Oracle 23ai Free.
3. **12.3 — Email Notifications (`feature/phase-12.3-email-notifications`):** Spring Mail, async `EmailNotificationSender`, delivery status/retry/dedup, `recipientEmail` on wire, MailHog in Compose.
4. **12.4 — AI Assistant (`feature/phase-12.4-ai-assistant`):** `assistant-service` (:8082, Spring AI `ChatClient`), atomic Lua rate limiter (10/hr), `Semaphore(5)` parallel `aiFeedbackDraft`, `503 ASSISTANT_UNAVAILABLE`.
5. **12.5 — Separate Auth Service (`feature/phase-12.5-auth-service`):** `auth-service` (:8083, `AUTH` schema), JWT (`userId`/`fullName`/`role`), safe two-step password migration, `POST /internal/users` + transactional outbox.
6. **12.6 — Refresh Tokens (`feature/phase-12.6-refresh-tokens`):** `RefreshToken` (7d, SHA-256 hash, rotation, replay revocation), 15m access token, `/auth/refresh` & `/auth/logout`.
7. **12.7 — API Gateway (`feature/phase-12.7-api-gateway`):** `api-gateway` (Spring Cloud Gateway), routing `/api/v1/auth/**`, `/api/v1/notifications/**`, `/api/**`, blocking `/internal/**` externally.
8. **12.8 — Final Integration & Bonus Acceptance (`feature/phase-12.8-bonus-acceptance`):** Full 5-service integration, Compose verification, full CI matrix, README + ERD + Postman final update.
