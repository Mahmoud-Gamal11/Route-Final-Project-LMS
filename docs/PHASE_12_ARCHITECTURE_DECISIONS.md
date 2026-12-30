# Route LMS — Phase 12 Architecture Decisions (ADRs)

**Date:** 2026-12-30  
**Status Legend:**
- **CONFIRMED:** Aligned directly with mandatory PDF requirements and existing verified architecture.
- **PROPOSED:** Recommended engineering approach awaiting owner sign-off at the relevant phase gate.
- **DEFERRED TO PHASE 12.X:** Intentionally left open until its implementing phase so Phase 12.1 is not blocked.

---

### ADR-01 — Transactional Outbox + Idempotent Upsert for Auth → LMS User Sync
- **Status:** `PROPOSED` (Finalized in **Phase 12.5**)
- **Context / Problem:** `auth-service` and `lms-service` own separate Oracle schemas (`AUTH`, `LMS`). If `auth-service` commits a new user and `POST /internal/users` fails, LMS cannot enroll or grade that user.
- **Chosen Approach:** Write `AUTH.AUTH_USERS` + `AUTH.USER_SYNC_OUTBOX(PENDING)` in one local transaction; attempt immediate sync in `@TransactionalEventListener(AFTER_COMMIT)`; retry pending rows via `@Scheduled` worker with exponential backoff; LMS `POST /internal/users` performs idempotent upsert by explicit `id`.
- **Alternatives Considered:** (a) Synchronous HTTP inside DB transaction (rejected: holds DB connection across network and breaks on LMS outage); (b) Distributed 2PC/XA (rejected: excessive complexity, poor availability); (c) Message broker like Kafka/RabbitMQ (rejected: adds unrequested infrastructure beyond Oracle + Redis).
- **Trade-offs:** Slight eventual-consistency window (milliseconds when LMS is healthy; seconds during outage) in exchange for zero lost users and no extra broker.
- **Security Implications:** `POST /internal/users` requires `X-Internal-Key` and is blocked at API Gateway.
- **Failure Behavior:** Bounded retries mark `FAILED_NEEDS_INTERVENTION` with `ERROR` log (no passwords in outbox payload).
- **Validation Criteria:** Integration test kills/mocks LMS down during register → outbox row stays `PENDING` → LMS recovers → retry reconciles user cleanly with identical `id`.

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
- **Status:** `CONFIRMED` (Implemented in **Phase 12.2**)
- **Context / Problem:** Enrolling inserts into `enrollments` without modifying `cohorts`, so `@Version` alone would not detect last-seat races.
- **Chosen Approach:** Add `@Version Long version` on `Cohort`, acquire `LockModeType.OPTIMISTIC_FORCE_INCREMENT` inside `EnrollmentService`, and wrap in an outer non-transactional facade performing **at most 1 automatic retry** on `ObjectOptimisticLockingFailureException`.
- **Alternatives Considered:** Pessimistic `SELECT FOR UPDATE` (rejected: PDF p. 15 explicitly mandates `@Version` optimistic locking + 1 retry); unbounded retry loop (rejected: violates spec & risks livelock).
- **Validation Criteria:** 10 concurrent threads on 1 free seat in real Oracle Testcontainer → exact 1 `201`, 9 `409 COHORT_FULL`, DB count = 1.

---

### ADR-05 — Wire-Carried `recipientEmail` + Async Failure-Isolated SMTP (Email Notifications)
- **Status:** `CONFIRMED` (Implemented in **Phase 12.3**)
- **Context / Problem:** `notification-service` must email every notification without querying `LMS.USERS`.
- **Chosen Approach:** `lms-service` resolves email from `LMS.USERS` and passes `recipientEmail` in `InternalNotificationEvent`. `notification-service` persists the in-app notification first, then sends email asynchronously with bounded retry (max 3), idempotency key, and `SKIPPED_INVALID_EMAIL` / `FAILED` status tracking.
- **Alternatives Considered:** Cross-schema query to `LMS.USERS` (rejected: violates DB-per-service); synchronous HTTP lookup back to LMS (rejected: tight coupling and latency).
- **Validation Criteria:** All 8 positive/negative/SMTP-failure/duplicate test cases pass with MailHog/mock SMTP.

---

### ADR-06 — Atomic Redis Lua Rate Limiter & `Semaphore(5)` AI Concurrency
- **Status:** `CONFIRMED` for atomic Lua + `Semaphore(5)` / `DEFERRED TO PHASE 12.4` for default AI provider
- **Context / Problem:** Non-atomic `GET`-then-`INCR` allows >10 concurrent `ask` requests; unbounded parallel AI feedback calls can overwhelm LLM quotas/threads.
- **Chosen Approach:** Single atomic Redis Lua script (`INCR` + conditional `EXPIRE 3600`) keyed strictly by JWT `userId` (11th → `429`; Redis outage → `503`, never silent bypass). Instructor `ai-feedback` uses service-wide `Semaphore(5)` with bounded `tryAcquire` and `finally` release; writes only `aiFeedbackDraft` (never grades).
- **Validation Criteria:** 15 concurrent `ask` requests → exact 10 allowed, 5 `429`; 10 concurrent `ai-feedback` requests → max 5 active simultaneously; failed AI calls release permits.

---

### ADR-07 — Gateway-Only Public Exposure & `/internal/**` Isolation
- **Status:** `PROPOSED` (Finalized in **Phase 12.7**)
- **Context / Problem:** `/internal/**` must never be reachable outside Docker network.
- **Chosen Approach:** Reactive Spring Cloud Gateway (`api-gateway`) takes external port `8080`, routes only `/api/v1/auth/**`, `/api/v1/notifications/**`, and `/api/**`; internal services expose no host ports in prod Compose.
- **Validation Criteria:** Gateway integration tests prove all 3 routes work and `/internal/**` returns `404`.

---

### ADR-08 — Dual Test Tier (Fast H2 + Real Oracle 23ai & Redis 7 Testcontainers)
- **Status:** `CONFIRMED` (Implemented in **Phase 12.1**)
- **Context / Problem:** H2 hides Oracle-specific bugs (`ORA-22848`, NULL ordering, locking), while running all 301 unit tests on Oracle containers is too slow.
- **Chosen Approach:** Preserve all 301 fast H2 tests; add real Oracle 23ai Free (`gvenzl/oracle-free:23-slim-faststart`) + Redis 7 Testcontainers `*IT.java` suites running in Maven & GitHub Actions, explicitly noting 23ai CI vs local 26ai Free differences.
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
