# Route LMS — Phase 12 Implementation Blueprint
## Master Architecture Audit & Seven-Bonus Engineering Plan (+45 Points)

**Date:** 2026-12-30  
**Repository:** `https://github.com/Mahmoud-Gamal11/Route-Final-Project-LMS`  
**Verified `origin/main` SHA:** `323a0c57e7c382e0de536bb7d706b31fba9a6380` (PR #11 merged)  
**Latest Verified `main` CI Run:** `52317603416` (`completed / success`)  
**Planning Branch:** `docs/phase-12-architecture-blueprint`  
**Authoritative Specification:** *Route LMS — Spring Boot Final Project* (November 27, 2026, 17 pages; Bonus Tasks 1–7, pp. 14–16)

---

## A. Current Repository Baseline Audit

| Component | Verified State on `main` (`323a0c5`) | Key Phase 12 Audit Findings |
|---|---|---|
| **`lms-service` (:8080)** | Java 21, Spring Boot 3.4.5, Maven, `ojdbc11`, Redis, `jjwt 0.12.6`, `springdoc 2.8.5` | **292/292** tests passing; currently owns `auth` (`register`/`login`), `user` (`password` column), and JWT issuance |
| **`notification-service` (:8081)** | Java 21, Spring Boot 3.4.5, Maven, `ojdbc11`, `jjwt 0.12.6`, `springdoc 2.8.5` | **9/9** tests passing; validates JWT locally (`userId`, `role`); `NOTIFY.NOTIFICATIONS` stores scalar `user_id` (no email column yet) |
| **Oracle Schemas (`FREEPDB1`)** | `LMS` (11 tables + `COHORT_REPORT_VIEW`), `NOTIFY` (`NOTIFICATIONS`); `ddl-auto=validate` | Local Windows Oracle 26ai occupies host port `1521` (must never be stopped/modified without permission) |
| **JWT Claims (`JwtService.java`)** | `sub=email`, `userId`, `role`, 60-minute expiration | Missing `fullName` claim required by Bonus 3 (p. 15); expiration must drop to 15 min in Bonus 2 (p. 14) |
| **`Cohort` Entity** | No `@Version` column yet | Requires `version NUMBER(19) DEFAULT 0 NOT NULL` + `@Version` + `OPTIMISTIC_FORCE_INCREMENT` for Bonus 5 |
| **`Submission` Entity** | `score`/`final_score` `NUMBER(12,2)`, `feedback` `CLOB` | Requires nullable `ai_feedback_draft CLOB` column for Bonus 4 |
| **Open PRs / User Files** | `0` open PRs; untracked `postman/Route lms/` & `postman/postman/collections/` | Preserved 100% untouched |

**Conflicting Specification Check:** No conflicting PDF files exist inside the repository; an earlier Phase 10 prompt had introduced Spring JDBC for Task 9, which was already reconciled back to the Nov 27, 2026 PDF (`@Immutable` JPA) in Phase 11 (`a953dce`). All 17 pages of the Nov 27, 2026 PDF were verified.

---

## B. Seven-Feature Requirement Matrix (+45 Points)

| # | Bonus (Pts) | Exact PDF Requirement (pp. 14–16) | Current Status | New / Modified Components | DB / Schema Changes | Key Risks & Controls |
|---|---|---|---|---|---|---|
| **B1** | **API Gateway (+5)** | Spring Cloud Gateway single entry point; routes `/api/v1/notifications/**` → `notification-service`, `/api/v1/auth/**` → `auth-service`, other `/api/**` → `lms-service`; `/internal/**` unreachable externally | Missing | New `api-gateway/` Maven module; Docker Compose port remapping; Postman `baseUrl` update | None | Avoid duplicate JWT auth; block `/internal/**` both by Gateway route absence AND removing host port bindings on internal services in prod Compose |
| **B2** | **Refresh Tokens (+5)** | `RefreshToken` (`token` unique, `user` M:1, `expiresAt` 7d, `revoked` false); login returns 15m access + 7d refresh; `POST /api/v1/auth/refresh` (public, 401 on expired/revoked/unknown); `POST /api/v1/auth/logout` revokes token | Missing | `RefreshToken` entity/repo/service inside `auth-service` (with SHA-256 token hash at rest + rotation) | New `refresh_tokens` table in `AUTH` schema (`uq_refresh_token`, `idx_refresh_user`) | Replay/reuse attacks → rotate on refresh + revoke family on reuse; update Postman login script to store `refreshToken` |
| **B3** | **Auth Service (+10)** | New `auth-service` (:8083) own schema (`AUTH`); sole owner of passwords, JWT issuance (`userId`, `fullName`, `role`), refresh tokens, register/login/profile/create-instructor; LMS keeps passwordless `users` synced via `POST /internal/users` (`X-Internal-Key`); README explains sync failure handling | Missing | New `auth-service/` module; LMS `InternalUserSyncController` (`POST /internal/users`); LMS `JwtAuthenticationFilter` stateless local validation; transactional outbox + retry | New `AUTH` Oracle user/schema (`auth_users`, `refresh_tokens`, `user_sync_outbox`); drop `password` from `lms.users` (nullable/dropped in migration) | **Highest-risk bonus:** ID mismatch or failed sync → use explicit IDs assigned by `auth-service`, idempotent upsert in LMS, transactional outbox + scheduled retry, and zero-downtime migration script |
| **B4** | **AI Assistant (+10)** | New `assistant-service` (:8082) using Spring AI `ChatClient` (OpenAI/Gemini/Ollama via config); LMS `POST /api/v1/lessons/{id}/ask` (enrolled student, lesson-only grounding, 10 req/student/hr, `503 ASSISTANT_UNAVAILABLE`); `POST /api/v1/assignments/{id}/ai-feedback` (instructor only, parallel max 5, saves `aiFeedbackDraft`, never assigns grade) | Missing | New `assistant-service/` module; LMS `AssistantClient` (`Semaphore(5)`, timeout, failure→503), `LessonAskRateLimiter` (Redis/in-memory), `LessonController`/`AssignmentController` endpoints | `ALTER TABLE lms.submissions ADD (ai_feedback_draft CLOB)` | Prompt injection & hallucination → strict system prompt + input length caps; CI tests mock `ChatClient`/HTTP so no paid API key is required in CI |
| **B5** | **Last-Seat Protection (+5)** | `@Version` optimistic locking on `Cohort` + 1 automatic retry; test starts 10 concurrent enrollments on 1 free seat → exactly 1 succeeds | Missing | `Cohort.version` (`@Version`), `CohortRepository.findByIdWithOptimisticForceIncrement`, outer non-transactional retry wrapper (`maxRetries=1`) around `EnrollmentService` | `ALTER TABLE lms.cohorts ADD (version NUMBER(19) DEFAULT 0 NOT NULL)` | Plain `@Version` won't fire on read-only capacity check → MUST use `LockModeType.OPTIMISTIC_FORCE_INCREMENT`; retry MUST happen outside the failed `@Transactional` boundary |
| **B6** | **Email Notifications (+5)** | Extend `notification-service` with Spring Mail; send every notification as email; add MailHog to Docker Compose | Missing | `spring-boot-starter-mail` in `notification-service`; `EmailNotificationSender` (async, failure-isolated); add `recipientEmail` to internal event payload; MailHog in `docker-compose.yml` | None (`NOTIFY.NOTIFICATIONS` unchanged; `recipientEmail` passed on wire) | Never query `lms.users` from `notification-service`; SMTP failure must log WARN and never fail notification persistence |
| **B7** | **Testcontainers (+5)** | Run `@SpringBootTest` against real Oracle & Redis containers started by Testcontainers, including in GitHub Actions | Missing | `testcontainers` + `oracle-free` + `redis` test dependencies; `AbstractOracleRedisIT` (`@Testcontainers`, `@DynamicPropertySource`, `ddl-auto=validate`, SQL init) | Reuses `database/init/01..04*.sql` | Oracle container startup time/RAM in GitHub Actions → use `gvenzl/oracle-free:23-slim-faststart` with container reuse/singleton pattern; keep fast H2 tests intact |

---

## C. Final Target Architecture

```mermaid
flowchart LR
    Client["Client / Swagger / Postman"] -->|HTTPS / HTTP :8080| GW["api-gateway (:8080)"]
    GW -->|/api/v1/auth/**| AUTH["auth-service (:8083 internal)"]
    GW -->|/api/v1/notifications/**| NOTIFY["notification-service (:8081 internal)"]
    GW -->|/api/**| LMS["lms-service (:8080 internal)"]

    AUTH -->|POST /internal/users (X-Internal-Key + Outbox)| LMS
    LMS -->|POST /internal/notifications (X-Internal-Key, async <=5)| NOTIFY
    LMS -->|POST /internal/ai/* (X-Internal-Key, <=5 parallel)| AI["assistant-service (:8082 internal)"]
    AI -->|Spring AI ChatClient| LLM["OpenAI / Gemini / Ollama"]
    NOTIFY -->|Spring Mail SMTP :1025| MH["MailHog (:1025 SMTP / :8025 UI)"]

    AUTH -->|AUTH schema| ORA[("Oracle 23ai/26ai Free :1521")]
    LMS -->|LMS schema| ORA
    NOTIFY -->|NOTIFY schema| ORA
    LMS -->|courses cache + ask rate limit| RED[("Redis 7 :6379")]
```

### Final Service & Database Ownership
| Service | Internal Port | Host Port (Prod Compose) | Owned Schema / Store | Notes |
|---|---:|---:|---|---|
| `api-gateway` | `8080` | `8080` | Stateless | Sole public entry point; never routes `/internal/**` |
| `lms-service` | `8080` | *(internal only)* | `LMS` + Redis | Passwordless `users` replica synced from `auth-service` |
| `notification-service` | `8081` | *(internal only)* | `NOTIFY` + MailHog SMTP | Validates shared JWT locally; sends email asynchronously |
| `assistant-service` | `8082` | *(internal only)* | Stateless | Spring AI `ChatClient`; internal-only (`X-Internal-Key`) |
| `auth-service` | `8083` | *(internal only)* | `AUTH` | Sole password & refresh-token owner; issues JWT (`userId`, `fullName`, `role`) |
| `oracle-db` | `1521` | *(internal only in prod)* | `AUTH`, `LMS`, `NOTIFY` | Single Oracle container, 3 isolated schemas, zero cross-schema FKs |
| `redis` | `6379` | *(internal only)* | In-memory | Course details cache (10m TTL) + lesson-ask rate limiter (10/hr) |
| `mailhog` | `1025` / `8025` | `8025` (dev/test UI only) | In-memory | Captures outbound emails in Docker Compose |

---

## D. Phased Implementation Roadmap (12.1 – 12.8)

| Sub-Phase | Scope | Branch Name | Completion Gate |
|---|---|---|---|
| **12.1** | **Testcontainers (Bonus 7):** Real Oracle Free + Redis containers + GitHub Actions integration | `feature/phase-12.1-testcontainers` | `@SpringBootTest` passes against real Oracle (`ddl-auto=validate`) + Redis in local & GitHub Actions |
| **12.2** | **Last-Seat Protection (Bonus 5):** `Cohort.version` (`@Version`) + `OPTIMISTIC_FORCE_INCREMENT` + 1 automatic retry | `feature/phase-12.2-last-seat-protection` | 10 concurrent threads on 1 free seat → **exact 1 success, 9 rejected**, DB count = 1, proven on real Oracle Testcontainer |
| **12.3** | **Email Notifications (Bonus 6):** Spring Mail + async `EmailNotificationSender` + MailHog in Compose | `feature/phase-12.3-email-notifications` | Every notification triggers async email; SMTP failure isolated; MailHog receives emails |
| **12.4** | **AI Assistant (Bonus 4):** `assistant-service` (:8082, Spring AI `ChatClient`), `/lessons/{id}/ask` (10/hr, `503`), `/assignments/{id}/ai-feedback` (max 5 parallel, `aiFeedbackDraft`) | `feature/phase-12.4-ai-assistant` | Lesson-only grounding, rate limit, `503 ASSISTANT_UNAVAILABLE`, `Semaphore(5)` concurrency, and DB persistence verified |
| **12.5** | **Separate Auth Service (Bonus 3):** `auth-service` (:8083, `AUTH` schema), JWT with `userId`/`fullName`/`role`, passwordless `lms.users`, `POST /internal/users` + transactional outbox retry | `feature/phase-12.5-auth-service` | Zero passwords in `lms.users`; LMS & Notification validate JWT locally; sync failure recovery verified & documented in README |
| **12.6** | **Refresh Tokens (Bonus 2):** `RefreshToken` entity (7d, hashed at rest, rotation), 15m access token, `/auth/refresh` & `/auth/logout` in `auth-service` | `feature/phase-12.6-refresh-tokens` | 15m access + 7d refresh; expired/revoked/unknown/reused tokens return `401`; logout revokes token |
| **12.7** | **API Gateway (Bonus 1):** `api-gateway` (Spring Cloud Gateway), routing all `/api/**`, isolating `/internal/**`, CORS, Postman migration | `feature/phase-12.7-api-gateway` | All APIs reachable via Gateway; `/internal/**` returns 404/unreachable externally |
| **12.8** | **Final Integration & Bonus Acceptance:** Full Compose verification, CI matrix, README + ERD + Postman final update | `feature/phase-12.8-bonus-acceptance` | All mandatory + 7 bonus acceptance gates pass; CI green |

---

## E. Security, Migration & Rollback Plan (Focus: Bonus 3 Auth Split)

1. **User ID Consistency:** `auth-service` assigns user IDs (`AUTH.AUTH_USERS.ID`). When synchronizing via `POST /internal/users` (`X-Internal-Key`), `lms-service` inserts/updates `LMS.USERS` using the **exact `id` supplied by `auth-service`** (removing identity auto-generation on `lms.users` or allowing explicit ID insert) so every `userId` claim in JWT matches `lms.users.id` and `notify.notifications.user_id` 1-to-1.
2. **Failure Recovery (Transactional Outbox Pattern):**
   - `auth-service` saves the new user AND an `OutboxEvent(status=PENDING)` in the **same local `@Transactional` DB transaction**.
   - An `@TransactionalEventListener(AFTER_COMMIT)` attempts immediate `POST /internal/users` (idempotent upsert by `id`).
   - If `lms-service` is down or times out, the outbox row remains `PENDING` and a background `@Scheduled` worker retries with exponential backoff (bounded attempts + `FAILED` dead-letter alert) until `lms-service` acknowledges `200`/`201`.
3. **Password Migration & Rollback Safety:**
   - Existing `LMS.USERS` rows are copied to `AUTH.AUTH_USERS` (preserving `id`, `email`, `password`, `full_name`, `phone`, `role`, `created_at`) before dropping `password` from `LMS.USERS`.
   - Rollback is preserved via Git branch isolation (every sub-phase is a separate PR) and non-destructive Oracle backup/export before running DDL drops on local dev DBs.
4. **Refresh Token Security (Bonus 2):**
   - Generate 32-byte `SecureRandom` opaque Base64URL token; return raw token once to client; store `SHA-256(token)` in `AUTH.REFRESH_TOKENS.TOKEN_HASH` (`UNIQUE`).
   - Rotate refresh token on every `/api/v1/auth/refresh` (mark old token `revoked=true`, issue new token); if a revoked token is replayed, revoke all active tokens for that user and return `401`.
