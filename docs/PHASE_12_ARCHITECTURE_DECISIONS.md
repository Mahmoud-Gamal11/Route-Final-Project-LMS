# Route LMS — Phase 12 Architecture Decisions (ADRs)

**Date:** 2026-12-30  
**Status Legend:**
- **PLANNED — NOT IMPLEMENTED:** Planned architecture aligned with the official PDF; implementation has NOT started and final confirmation requires completing the target phase and passing its acceptance tests.
- **PROPOSED:** Recommended engineering approach awaiting owner sign-off at the relevant phase gate (NOT implemented).
- **DEFERRED TO PHASE 12.X:** Intentionally left open until its implementing phase so Phase 12.1 is not blocked (NOT implemented).

> **Note:** No Phase 12 bonus feature has been implemented yet. Every ADR below describes planned future work only.

---

### ADR-01 — Transactional Outbox + Idempotent Upsert for Auth → LMS User Sync
- **Status:** `PROPOSED` (Finalized in **Phase 12.5**)
- **Context / Problem:** `auth-service` and `lms-service` own separate Oracle schemas (`AUTH`, `LMS`). If `auth-service` commits a new user and `POST /internal/users` fails, LMS cannot enroll or grade that user.
- **Chosen Approach:** Write `AUTH.AUTH_USERS` + `AUTH.USER_SYNC_OUTBOX(PENDING)` in one local transaction; attempt immediate sync in `@TransactionalEventListener(AFTER_COMMIT)`; retry pending rows via `@Scheduled` worker with exponential backoff; LMS `POST /internal/users` performs idempotent upsert by explicit `id`.
- **Alternatives Considered:** (a) Synchronous HTTP inside DB transaction (rejected: holds DB connection across network and breaks on LMS outage); (b) Distributed 2PC/XA (rejected: excessive complexity, poor availability); (c) Message broker like Kafka/RabbitMQ (rejected: adds unrequested infrastructure beyond Oracle + Redis).
- **Trade-offs:** Slight eventual-consistency window (milliseconds when LMS is healthy; seconds during outage) in exchange for zero lost users and no extra broker.
- **Security Implications:** `POST /internal/users` requires `X-Internal-Key` and is blocked at API Gateway.
- **Failure Behavior:** Bounded retries mark `FAILED_NEEDS_INTERVENTION` with `ERROR` log (no passwords in outbox payload).
- **Validation Criteria:** Integration test kills/mocks LMS down during register → outbox row stays `PENDING` → LMS recovers → retry reconciles user cleanly with identical `id`; pre-drop rollback test passes before dropping `LMS.USERS.PASSWORD`.

---

### ADR-02 — JWT Signing Algorithm & Key Ownership (`HS256` vs `RS256`)
- **Status:** `DEFERRED TO PHASE 12.5`
- **Context / Problem:** Currently `lms-service` and `notification-service` share a symmetric `HS256` secret (`JWT_SECRET`). Once `auth-service` becomes the sole JWT issuer (Bonus 3), sharing a symmetric signing secret would technically allow downstream services to forge tokens if compromised.
- **Proposed Options:**
  - *Option A (`RS256` Asymmetric — Recommended):* `auth-service` signs with RSA-2048 private key; `lms-service` & `notification-service` validate with public key (or JWKS) + `kid` header for rotation.
  - *Option B (`HS256` Shared Secret):* Preserves exact current `jjwt 0.12.6` config (`JWT_SECRET`), lower operational overhead, matches PDF p. 12 ("same secret").
- **Trade-offs:** `RS256` improves least-privilege security; `HS256` is simpler to configure via `.env`. Both validate `iss`, `aud`, `exp` (15m), `nbf`, `userId`, `fullName`, `role` statelessly without calling `auth-service`.
- **Validation Criteria:** Cross-service JWT test proves LMS & Notification validate `auth-service` tokens locally and reject tampered, expired, or wrong-issuer tokens (`401`).

---

### ADR-03 — Hashed Refresh Tokens with Rotation & Reuse Detection
- **Status:** `PROPOSED` (Finalized in **Phase 12.6**)
- **Context / Problem:** Refresh tokens live 7 days in `AUTH.REFRESH_TOKENS`; storing plaintext tokens risks session hijacking if DB backups leak.
- **Chosen Approach:** Generate 256-bit `SecureRandom` opaque token, return raw value once, store `SHA-256(token)` (`UNIQUE`), rotate on every `/api/v1/auth/refresh`, and revoke all user sessions on replay of an already-revoked token.
- **Alternatives Considered:** Plaintext token storage (rejected: weaker security); JWT-based stateless refresh tokens (rejected: cannot be immediately revoked on `/auth/logout` without DB state anyway).
- **Security & Failure Behavior:** Expired/revoked/unknown/replayed tokens always return `401`; concurrent refreshes on the same token allow at most 1 rotation via DB unique/lock check.
- **Validation Criteria:** Unit & Oracle integration tests verify 15m access TTL, 7d refresh TTL, rotation, logout revocation, and replay → `401`.

---

### ADR-04 — `OPTIMISTIC_FORCE_INCREMENT` + Outer Single-Retry Wrapper (Last-Seat)
- **Status:** `IMPLEMENTED & VERIFIED` (**Phase 12.2**)
- **Context / Problem:** Enrolling inserts into `enrollments` without modifying `cohorts`, so `@Version` alone would not detect last-seat races.
- **Chosen Approach:** Added `@Version @Column(name = "version", nullable = false) Long version` on `Cohort` (`database/init/02-lms-schema.sql` + `database/migrations/V3__cohort_optimistic_locking_version.sql`, executed strictly as `SYS AS SYSDBA` inside `FREEPDB1`). Extracted single transactional attempt into `EnrollmentTransactionService.enrollOnce` (`@Transactional`), which calls `entityManager.lock(cohort, LockModeType.OPTIMISTIC_FORCE_INCREMENT)` so competing enrollments on the same `Cohort` version conflict at flush/commit, and narrows `DataIntegrityViolationException` → `ConflictException("ALREADY_ENROLLED")` strictly to `uq_enrollments_student_cohort` (preserving cause and re-throwing unrelated integrity errors). Kept `EnrollmentService.enroll` strictly non-transactional so that on `ObjectOptimisticLockingFailureException`/`OptimisticLockException`, at most **1 automatic retry** executes in a completely fresh transaction (re-reading cohort, version, and active enrollment count). Retrying inside the original failed transaction is explicitly avoided because a rolled-back persistence context cannot be safely reused.
- **Alternatives Considered:** Pessimistic `SELECT FOR UPDATE` (rejected: PDF p. 15 explicitly mandates `@Version` optimistic locking + 1 retry); unbounded retry loop (rejected: violates spec & risks livelock).
- **Validation Criteria:** Verified in `LastSeatConcurrencyTestcontainersIT` (10 concurrent threads on 1 free seat in real Oracle 23ai Free → exact 1 success, 9 `409 COHORT_FULL`, DB `ACTIVE` count = 1, 1 `EnrollmentConfirmed` event), `EnrollmentOptimisticRetryTest` (5/5), and `OracleV3MigrationIT` (1/1).

---

### ADR-05 — Wire-Carried `recipientEmail` + Crash-Safe Lease-Based `NOTIFY.EMAIL_OUTBOX` (Email Notifications)
- **Status:** `PLANNED — NOT IMPLEMENTED` (Target: **Phase 12.3**)
- **Context / Problem:** `notification-service` must email every notification without querying `LMS.USERS`; `@TransactionalEventListener(AFTER_COMMIT)` alone loses emails on JVM crash; and a worker crashing after marking a row `PROCESSING` could leave it permanently stuck.
- **Chosen Approach:** `lms-service` resolves email from `LMS.USERS` and passes `recipientEmail` in `InternalNotificationEvent`. `notification-service` persists `NOTIFY.NOTIFICATIONS` + durable `NOTIFY.EMAIL_OUTBOX` (`idempotency_key UNIQUE`, `status`, `attempts`, `next_retry_at`, `locked_until`, `locked_by`, `version`) in one local transaction. Workers claim due `PENDING` rows OR expired `PROCESSING` leases (`locked_until < now`) atomically with a lease timeout (e.g., 60s), retry transient failures (max 3 with backoff), and mark permanent failures `FAILED_NEEDS_INTERVENTION`.
- **Delivery Semantics & Trade-offs:** External SMTP delivery under retry is **at-least-once**, not strictly exactly-once: DB `idempotency_key` prevents duplicate outbox rows and atomic lease claims prevent concurrent sends, but a crash *after* SMTP acceptance and *before* committing `SENT` can trigger a retry duplicate after lease expiry. Provider-side idempotency keys may optionally narrow this window in production.
- **Alternatives Considered:** In-memory async listener only (rejected: loses emails on crash/restart); unleased `PROCESSING` status (rejected: stuck rows on worker crash); cross-schema query to `LMS.USERS` (rejected: violates DB-per-service).
- **Validation Criteria:** Crash-after-claim + lease-expiration recovery, SMTP-accepted-then-crash-before-`SENT`, uncertain SMTP retry, duplicate worker claims, recorded `SENT` non-resend, and MailHog delivery tests all pass.

---

### ADR-06 — Atomic Redis Lua Rate Limiter & `assistant-service`-Local `Semaphore(5)` AI Concurrency
- **Status:** `PLANNED — NOT IMPLEMENTED` for atomic Lua + `assistant-service` `Semaphore(5)` / `DEFERRED TO PHASE 12.4` for default AI provider (Target: **Phase 12.4**)
- **Context / Problem:** Non-atomic `GET`-then-`INCR` allows >10 concurrent `ask` requests; unbounded parallel AI feedback calls can overwhelm LLM quotas/threads; and a Java `Semaphore(5)` is process-local, so it must live at the actual AI invocation boundary inside `assistant-service`.
- **Chosen Approach:** Single atomic Redis Lua script (`INCR` + conditional `EXPIRE 3600`) in `lms-service` keyed strictly by JWT `userId` (11th → `429`; Redis outage → `503`, never silent bypass). For instructor `ai-feedback`, enforce `Semaphore(5)` **inside `assistant-service`** at the `ChatClient` invocation boundary (bounded `tryAcquire` + `finally` release; `lms-service` does not claim global AI concurrency enforcement) and constrain deployment specifically to **exactly 1 running `assistant-service` instance (`replicas: 1`)**; writes only `aiFeedbackDraft` (never grades).
- **Alternatives Considered:** Option B — Redis-backed distributed concurrency limiter with atomic lease TTL and crash recovery (required only if `assistant-service` is horizontally scaled to >1 instance later).
- **Validation Criteria:** 15 concurrent `ask` requests → exact 10 allowed, 5 `429`; 10 concurrent `ai-feedback` requests hitting `assistant-service` → max 5 simultaneous `ChatClient` calls; failed AI calls release permits; deployment check verifies exactly 1 running `assistant-service` instance.

---

### ADR-07 — Gateway-Only Public Exposure & `/internal/**` Isolation
- **Status:** `PROPOSED` (Target: **Phase 12.7** — NOT implemented)
- **Context / Problem:** `/internal/**` must never be reachable outside Docker network.
- **Chosen Approach:** Reactive Spring Cloud Gateway (`api-gateway`) takes external port `8080`, routes only `/api/v1/auth/**`, `/api/v1/notifications/**`, and `/api/**`; internal services expose no host ports in prod Compose.
- **Validation Criteria:** Gateway integration tests prove all 3 routes work and `/internal/**` returns `404`.

---

### ADR-08 — Dual Test Tier (Fast H2 + Real Oracle 23ai & Redis 7 Testcontainers)
- **Status:** `PLANNED — NOT IMPLEMENTED` (Target: **Phase 12.1**)
- **Context / Problem:** H2 hides Oracle-specific bugs (`ORA-22848`, NULL ordering, locking), while running all 301 unit tests on Oracle containers is too slow.
- **Chosen Approach:** Preserve all 301 fast H2 tests; add real Oracle 23ai Free (`gvenzl/oracle-free:23-slim-faststart`) + Redis 7 Testcontainers `*IT.java` suites in Phase 12.1 covering **existing** LMS & Notification behavior (no `@Version` dependency until Phase 12.2), explicitly noting 23ai CI vs local 26ai Free differences.
- **Validation Criteria:** Real Oracle + Redis Testcontainers ITs pass in GitHub Actions on `lms-service` and `notification-service`.

---

## Summary of Open Decisions & Phase Timing

| Decision | Status | Finalize In |
|---|---|---|
| AI provider default for local live demo (Ollama vs Gemini vs OpenAI) & exact Spring AI `1.0.x` BOM | `DEFERRED` | **Phase 12.4** |
| JWT signing algorithm (`RS256` asymmetric vs `HS256` shared secret) | `DEFERRED` | **Phase 12.5** |
| Refresh token rotation & family-revocation policy (ADR-03) | `PROPOSED` | **Phase 12.6** |
| API Gateway external host port (`8080`) & exact Spring Cloud `2024.0.x` patch | `PROPOSED` | **Phase 12.7** |
| **Phase 12.1 Start Gate:** Approve Phase 12.0 blueprint PR #12 to begin **Phase 12.1 (Testcontainers)** | **READY NOW** | **Now** |
