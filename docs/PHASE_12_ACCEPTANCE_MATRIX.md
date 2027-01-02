# Route LMS — Phase 12 Final Acceptance Matrix (+45 Bonus Points)

**Authoritative Source:** *Route LMS — Spring Boot Final Project* (November 27, 2026, pp. 14–16)

Every bonus below uses objective, measurable Pass/Fail criteria. No bonus is marked complete until all positive, negative, failure/concurrency, and CI gates pass.

---

### Bonus 7 — Testcontainers (+5 Points) — Phase 12.1
- **Requirement (PDF pp. 15–16):** Run `@SpringBootTest` against real Oracle and Redis containers started by Testcontainers, including inside GitHub Actions.
- **Dependencies:** Existing `lms-service` & `notification-service` + `database/init/01..04*.sql`.
- **DB / API / Security Impact:** Zero production API/schema changes; test profile runs `ddl-auto=validate` against real Oracle 23ai Free (`gvenzl/oracle-free:23-slim-faststart`) and real `redis:7-alpine`.
- **Positive Tests:** (1) `ddl-auto=validate` succeeds on real Oracle `LMS` & `NOTIFY` schemas; (2) `CohortReportRepository.findByMinEnrollments` executes against real Oracle `COHORT_REPORT_VIEW` (`@Immutable`, `:minEnrollments`, NULL-last); (3) `CourseRepository`/`CourseService` CLOB queries execute without `ORA-22848`; (4) Redis cache miss → `courses::{id}` created with TTL > 0 → cache hit executes 0 SQL → update/lesson/publish/archive evicts key; (5) existing transaction rollback reverts Oracle rows cleanly. *(Does NOT require future `@Version` from Phase 12.2.)*
- **Negative / Failure Tests:** (1) Constraint violation (`CHECK`/`UNIQUE`) rejected by real Oracle; (2) Redis container stopped → application handles unavailability predictably and recovers when Redis restarts; (3) TTL expiration causes cache miss after configured test TTL elapses.
- **CI Verification:** GitHub Actions runs real Oracle + Redis Testcontainers on `lms-service` and `notification-service` jobs and exits 0.
- **Definition of Done:** All Oracle + Redis Testcontainers ITs pass locally and in GitHub Actions; report explicitly documents 23ai CI vs local 26ai differences.

---

### Bonus 5 — Last-Seat Protection (+5 Points) — Phase 12.2 (`IMPLEMENTED & VERIFIED`)
- **Requirement (PDF p. 15):** Prevent concurrent overbooking on the last seat using `@Version` optimistic locking on `Cohort` + 1 automatic retry; prove with 10 simultaneous enrollments on 1 free seat → exactly 1 succeeds.
- **Dependencies:** Phase 12.1 (real Oracle Testcontainer).
- **DB / API / Security Impact:** Added `version NUMBER(19) DEFAULT 0 NOT NULL` in `database/init/02-lms-schema.sql` and `database/migrations/V3__cohort_optimistic_locking_version.sql`; added `@Version Long version` on `Cohort`; `EnrollmentTransactionService.enrollOnce` applies `EntityManager.lock(cohort, LockModeType.OPTIMISTIC_FORCE_INCREMENT)` inside `@Transactional`; non-transactional `EnrollmentService.enroll` performs at most 1 automatic retry in a fresh transaction on `ObjectOptimisticLockingFailureException`/`OptimisticLockException`. Existing `POST /api/v1/cohorts/{id}/enrollments` contract & 4-rule order unchanged.
- **Positive Tests:** `EnrollmentServiceTest`, `EnrollmentOptimisticRetryTest` (5/5), and `LastSeatConcurrencyTestcontainersIT` verify normal enrollment & withdrawn reactivation increment `cohorts.version`, and 1 retry succeeds in a fresh transaction when a seat remains available.
- **Negative / Concurrency Tests:** `LastSeatConcurrencyTestcontainersIT` runs 10 concurrent threads (`CountDownLatch` barrier) against real Oracle 23ai Free (`capacity=1`, 0 active) → **exact 1 success, exact 9 `409 COHORT_FULL`, DB `ACTIVE` count == 1, 0 duplicates, 1 `EnrollmentConfirmed` notification**. Retry limit test verifies max 2 attempts (1 retry) and 0 notifications on double conflict. `OracleV3MigrationIT` verifies V3 migration preserves existing cohorts with `version = 0` and passes `ddl-auto=validate`.
- **CI Verification:** Passed in GitHub Actions against real Oracle 23ai Free (`LastSeatConcurrencyTestcontainersIT` 4/4, `OracleV3MigrationIT` 1/1, `lms-service` 330/330 unit + 19/19 ITs).
- **Definition of Done:** **SATISFIED** — Zero overbooking proven on real Oracle 23ai Free; existing 4 enrollment rule tests pass without regression.

---

### Bonus 6 — Email Notifications (+5 Points) — Phase 12.3
- **Requirement (PDF p. 15):** `notification-service` sends every notification as an email via Spring Mail; add MailHog to `docker-compose.yml`.
- **Dependencies:** Existing `notification-service` + `lms-service` `NotificationClient`.
- **DB / API / Security Impact:** Add `recipientEmail` to `InternalNotificationEvent` wire payloads (no cross-schema DB queries); add durable `NOTIFY.EMAIL_OUTBOX` table (`idempotency_key UNIQUE`, `status`, `attempts`, `next_retry_at`, `locked_until`, `locked_by`, `version`) persisted in the same local transaction as `NOTIFY.NOTIFICATIONS`; add MailHog (`1025`/`8025`) in `docker-compose.yml`; no SMTP secrets in Git.
- **Positive Tests:** `ENROLLMENT_CONFIRMED`, `SUBMISSION_GRADED`, and `CERTIFICATE_ISSUED` each persist an in-app notification + durable `EMAIL_OUTBOX` row and deliver 1 matching email to MailHog/mock SMTP (`status=SENT`).
- **Negative / Crash-Recovery / Failure Tests (Honest At-Least-Once Semantics):**
  1. Missing / invalid `recipientEmail` → in-app notification persists, outbox marked `SKIPPED_INVALID_EMAIL`.
  2. **Crash after claim before SMTP send:** row stuck in `PROCESSING` with `locked_until`; once lease expires, another worker reclaims and delivers it.
  3. **Lease expiration and recovery:** expired `PROCESSING` row (`locked_until < now`) is reclaimed atomically without manual intervention.
  4. **SMTP accepted, followed by crash before `SENT` persistence:** row remains `PROCESSING` until lease expires, then retries under documented at-least-once semantics (residual duplicate-delivery window explicitly documented; never claiming impossible exactly-once external SMTP).
  5. **Retry after uncertain SMTP outcome / timeout → recovery:** in-app notification remains readable throughout SMTP outage; bounded retry (max 3 with backoff) succeeds once SMTP recovers.
  6. **Duplicate worker claims & duplicate event delivery:** atomic claim (`UPDATE ... WHERE (status='PENDING' ...) OR (status='PROCESSING' AND locked_until < :now)`) prevents concurrent duplicate claims; unique `idempotency_key` prevents duplicate outbox rows.
  7. **Successful recorded `SENT` delivery:** never intentionally resent on subsequent worker polls.
  8. Upstream LMS operation remains successful regardless of SMTP failure.
- **CI Verification:** `notification-service` Maven tests + `docker compose config` pass in CI.
- **Definition of Done:** All lease-recovery, crash-window, retry, duplicate-claim, and SMTP-isolation scenarios pass; MailHog and at-least-once semantics documented in README.

---

### Bonus 4 — AI Assistant with Spring AI (+10 Points) — Phase 12.4
- **Requirement (PDF p. 15):** New `assistant-service` (:8082) using Spring AI `ChatClient` (OpenAI/Gemini/Ollama via config); LMS `POST /api/v1/lessons/{id}/ask` (enrolled student, lesson-only grounding, 10/student/hr, `503 ASSISTANT_UNAVAILABLE`); `POST /api/v1/assignments/{id}/ai-feedback` (instructor only, max 5 parallel, saves `aiFeedbackDraft`, instructor grades manually).
- **Dependencies:** Phase 12.1 (Redis Testcontainer for atomic Lua rate limiter).
- **DB / API / Security Impact:** `ALTER TABLE lms.submissions ADD (ai_feedback_draft CLOB)`; internal `assistant-service` endpoints protected by `X-Internal-Key`; student ID read exclusively from JWT; no AI API keys in Git.
- **Positive Tests:** Enrolled student receives lesson-grounded answer; out-of-scope question returns explicit "not covered by lesson" response; instructor generates `aiFeedbackDraft` for all ungraded submissions while `score`/`finalScore`/`status` stay untouched (`SUBMITTED`).
- **Negative / Concurrency Tests:** (1) Unenrolled student → `403`; (2) non-owning instructor / student on `ai-feedback` → `403`; (3) requests 1–10 succeed, request 11 within 1 hour (even across different lessons/params) → `429`; (4) 15 concurrent `ask` requests by same student → **exact 10 allowed, 5 return `429`** (atomic Lua script); (5) `assistant-service` down/timeout → `503 ASSISTANT_UNAVAILABLE`; (6) 10 parallel `ai-feedback` requests hitting `assistant-service` → max observed simultaneous AI provider (`ChatClient`) calls `<= 5` enforced by `Semaphore(5)` **inside `assistant-service`**, with permits released in `finally` even after exceptions/timeouts; (7) **single-instance deployment check:** verifies exactly **one running `assistant-service` instance (`replicas: 1`)** in `docker-compose.yml` (LMS does not claim to enforce the global AI concurrency limit).
- **CI Verification:** `build-assistant-service` (mocked `ChatClient` + non-root Docker build) and updated `build-lms-service` pass in CI.
- **Definition of Done:** Grounding, atomic rate limit, `503` handling, `Semaphore(5)`, and draft-only persistence all verified.

---

### Bonus 3 — Separate Auth Service (+10 Points) — Phase 12.5
- **Requirement (PDF pp. 14–15):** New `auth-service` (:8083, `AUTH` schema); sole owner of passwords & JWT (`userId`, `fullName`, `role`); register/login/profile/create-instructor moved to `auth-service`; passwordless `lms.users` synced via `POST /internal/users` (`X-Internal-Key`); README explains sync failure handling.
- **Dependencies:** Phase 12.1 (Oracle Testcontainer).
- **DB / API / Security Impact:** New `AUTH` Oracle schema (`auth_users`, `user_sync_outbox`); two-step safe removal of `lms.users.password` (nullable first, drop only after cutover verification); stateless local JWT validation in LMS & Notification (`userId`, `fullName`, `role`, `iss`, `aud`, `exp`, `nbf`).
- **Positive Tests:** Register/login/profile/create-instructor succeed on `auth-service`; `POST /internal/users` creates/upserts matching `id` in `lms.users` without password; LMS & Notification accept `auth-service` JWT locally with zero calls to `auth-service`.
- **Negative / Failure / Rollback Tests:** (1) `POST /internal/users` missing/wrong `X-Internal-Key` → `401`; (2) duplicate `POST /internal/users` call → idempotent `200`, no duplicate row; (3) LMS down during registration → `auth-service` commits `AUTH_USERS` + `USER_SYNC_OUTBOX(PENDING)`, retry worker reconciles when LMS returns; (4) pre-cutover migration validation verifies IDs, roles, emails, password hashes, and Oracle sequence alignment and aborts on conflicts; (5) **pre-drop rollback test** verifies legacy `LMS.USERS.PASSWORD` remains intact and rollback succeeds before executing the final column drop.
- **CI Verification:** `build-auth-service` (Maven + Oracle Testcontainer + non-root Docker build) + LMS/Notification regression pass.
- **Definition of Done:** Final zero-password-in-LMS acceptance gate passed **only after** verified cutover, JWT local validation, outbox recovery, and pre-drop rollback test all succeed; outbox reconciliation documented in README.

---

### Bonus 2 — Refresh Tokens (+5 Points) — Phase 12.6
- **Requirement (PDF p. 14):** `RefreshToken` entity (`token` unique, `user` M:1, `expiresAt` 7d, `revoked` false); login returns 15m access + 7d refresh; `POST /api/v1/auth/refresh` returns new access token (401 on expired/revoked/unknown); `POST /api/v1/auth/logout` revokes token.
- **Dependencies:** Phase 12.5 (`auth-service`).
- **DB / API / Security Impact:** `AUTH.REFRESH_TOKENS` table (`token_hash VARCHAR2(64) UNIQUE`, `user_id FK`, `expires_at`, `revoked NUMBER(1) DEFAULT 0`); access token TTL = 15 min; refresh token TTL = 7 days.
- **Positive Tests:** Login returns 15m access + 7d refresh; `/auth/refresh` returns new valid access token & rotates refresh token; `/auth/logout` marks token `revoked=true`.
- **Negative / Concurrency Tests:** Expired token → `401`; revoked token → `401`; unknown token → `401`; replay of already-rotated token → `401` and revokes user's active tokens; concurrent refresh on same token allows only 1 valid rotation.
- **CI Verification:** `build-auth-service` passes in CI with Oracle Testcontainer `ddl-auto=validate`.
- **Definition of Done:** 15m/7d lifetimes, rotation, revocation, and `401` error cases all verified.

---

### Bonus 1 — API Gateway (+5 Points) — Phase 12.7
- **Requirement (PDF p. 14):** Spring Cloud Gateway as single external entry point routing `/api/v1/notifications/**` → `notification-service`, `/api/v1/auth/**` → `auth-service`, other `/api/**` → `lms-service`; `/internal/**` unreachable from outside Docker network.
- **Dependencies:** Phases 12.3–12.6 (all backend services exist).
- **DB / API / Security Impact:** Zero DB schema; single external port (`8080`) in prod Compose; internal services have no external host port bindings; `Authorization` header and CORS preserved.
- **Positive Tests:** Gateway routes `/api/v1/auth/**` → `auth-service`, `/api/v1/notifications/**` → `notification-service`, `/api/v1/courses/**` & `/api/v1/admin/**` → `lms-service`, preserving JWT headers and status codes.
- **Negative / Security Tests:** External calls to `/internal/notifications`, `/internal/users`, `/internal/ai/**` through Gateway return `404` (never routed); internal service-to-service HTTP over `route-lms-net` continues succeeding.
- **CI Verification:** `build-api-gateway` (Maven + route/security tests + non-root Docker build) + full 5-service CI matrix green.
- **Definition of Done:** All external traffic flows through Gateway; `/internal/**` proven unreachable externally; Postman updated to Gateway base URL.
