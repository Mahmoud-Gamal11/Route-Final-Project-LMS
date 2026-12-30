# Route LMS — Phase 12 Architecture Decisions (ADRs) & Open Decisions

**Date:** 2026-12-30  
**Scope:** Architectural decisions governing Phase 12 (Bonuses 1–7) prior to implementation.

---

## 1. Architecture Decision Records

### ADR-01 — Transactional Outbox + Idempotent Upsert for Auth → LMS User Sync (Bonus 3)
- **Context:** When `auth-service` creates a user (register or create-instructor), it must sync the user to `lms-service` via `POST /internal/users` (`X-Internal-Key`). If `lms-service` is temporarily down after `auth-service` commits, LMS would be missing the user row needed for enrollments/submissions.
- **Decision:** Persist both `AUTH_USERS` and a `USER_SYNC_OUTBOX` row in the same local `@Transactional` boundary in `auth-service`. Attempt immediate HTTP sync in `@TransactionalEventListener(AFTER_COMMIT)`; on failure, a `@Scheduled` retry worker replays pending outbox rows with exponential backoff. `lms-service`'s `POST /internal/users` performs an idempotent upsert keyed by `id`.
- **Consequence:** Guarantees eventual consistency without distributed 2PC transactions and directly answers the official PDF's mandatory README question (p. 15).

### ADR-02 — Explicit User ID Propagation & Stateless JWT Validation (Bonus 3)
- **Context:** `lms-service` currently loads `UserDetails` from `lms.users` on each request and omits `fullName` from JWT claims.
- **Decision:** `auth-service` issues JWTs carrying `sub` (email), `userId`, `fullName`, and `role`. Both `lms-service` and `notification-service` validate the JWT signature/expiry locally (zero per-request calls to `auth-service`). `lms.users` stores the exact `id` assigned by `auth-service` and drops the `password` column.

### ADR-03 — Hashed Refresh Tokens with Rotation & Reuse Detection (Bonus 2)
- **Context:** Storing raw refresh tokens in Oracle exposes active sessions if DB dumps leak.
- **Decision:** Generate 256-bit `SecureRandom` opaque tokens, return the raw token once on login/refresh, and persist `SHA-256(token)` in `AUTH.REFRESH_TOKENS` (`expiresAt = now + 7 days`, `revoked = false`). Rotate on every `/api/v1/auth/refresh`; if a previously revoked token is replayed, revoke all active refresh tokens for that user and return `401`. Access token TTL changes from 60 min → 15 min per PDF p. 14.

### ADR-04 — `OPTIMISTIC_FORCE_INCREMENT` + Outer Single-Retry Wrapper (Bonus 5)
- **Context:** Enrolling a student inserts into `enrollments` without updating any column on `cohorts`, so a plain `@Version` on `Cohort` would never increment or detect concurrent last-seat races.
- **Decision:** Add `@Version Long version` to `Cohort`, lock the cohort row with `LockModeType.OPTIMISTIC_FORCE_INCREMENT` inside `EnrollmentService.enrollInCohort`, and wrap the call in an outer non-transactional `EnrollmentRetryFacade` catching `ObjectOptimisticLockingFailureException` for **at most 1 automatic retry** (re-reading capacity on retry; returning `409 COHORT_FULL` if seat is taken).

### ADR-05 — Wire-Carried `recipientEmail` for Email Notifications (Bonus 6)
- **Context:** `notification-service` owns only `NOTIFY.NOTIFICATIONS` (scalar `user_id`) and is strictly forbidden from reading `LMS.USERS` or `AUTH.AUTH_USERS`.
- **Decision:** Add an optional/validated `recipientEmail` field to `InternalNotificationEvent` payloads dispatched by `lms-service`. `notification-service` persists the notification first, then dispatches email asynchronously via Spring Mail (`JavaMailSender`) with try/catch failure isolation so SMTP outages never break notification persistence.

### ADR-06 — Provider-Agnostic Spring AI `ChatClient` + Redis Rate Limiter (Bonus 4)
- **Context:** `assistant-service` (:8082) must support OpenAI, Gemini, or local Ollama via configuration without hardcoding keys or assuming free hosted APIs.
- **Decision:** Configure Spring AI `ChatClient` purely via env vars (`AI_PROVIDER`, `AI_MODEL`, `AI_API_KEY` / `OLLAMA_BASE_URL`). Enforce the 10-questions/student/hour limit in `lms-service` using Redis atomic `INCR` + 1-hour `EXPIRE` (with in-memory fallback in H2 `test` profile), keyed by authenticated `userId` (never client-supplied). Use `Semaphore(5)` + virtual threads for `/assignments/{id}/ai-feedback`.

### ADR-07 — Gateway-Only Public Exposure & `/internal/**` Isolation (Bonus 1)
- **Context:** `/internal/notifications`, `/internal/users`, and `/internal/ai/**` must never be reachable from outside the Docker network.
- **Decision:** `api-gateway` routes ONLY `/api/v1/auth/**`, `/api/v1/notifications/**`, and `/api/**` (no route for `/internal/**`). In `docker-compose.yml`, only `api-gateway` publishes external HTTP port `8080` (internal services communicate over `route-lms-net` without host port bindings in prod).

### ADR-08 — Dual Test Tier: Fast H2 Unit/Slice + Real Testcontainers IT (Bonus 7)
- **Context:** Replacing all 301 fast H2 tests with Oracle containers would make local TDD too slow.
- **Decision:** Keep all existing H2 unit/MockMvc/integration tests (`*Test.java`) fast and add dedicated `*IT.java` / Testcontainers `@SpringBootTest` suites (`gvenzl/oracle-free:23-slim-faststart` + `redis:7-alpine`) running in Maven & GitHub Actions.

---

## 2. Open Decisions Requiring Owner Approval Before Phase 12.1

Please confirm these 4 choices before starting Phase 12.1:

1. **AI Provider Default for Local Dev / Demo (Bonus 4):** Which provider do you plan to use for local live demos — **Ollama (free local model)**, **Google Gemini API**, or **OpenAI**? *(CI tests will mock `ChatClient` so no paid key is required in CI either way.)*
2. **External Host Port for API Gateway (Bonus 1):** In `docker-compose.yml`, should `api-gateway` take external port **`8080`** (making `lms-service` internal-only on `route-lms-net:8080`, matching standard gateway topology) so all existing Postman URLs (`http://localhost:8080/api/v1/...`) keep working seamlessly through the Gateway? *(Recommended: Yes — `api-gateway` on host `8080`, all internal services unexposed externally.)*
3. **Refresh Token Storage (Bonus 2):** Approve **SHA-256 hashed tokens at rest + rotation on refresh** (ADR-03)? *(Recommended: Yes — strictly satisfies PDF p. 14 while meeting production security standards.)*
4. **Execution Order Confirmation:** Approve the recommended 8-step sequence **12.1 Testcontainers → 12.2 Last-Seat → 12.3 Email/MailHog → 12.4 AI Assistant → 12.5 Auth Service → 12.6 Refresh Tokens → 12.7 API Gateway → 12.8 Final Acceptance**?
