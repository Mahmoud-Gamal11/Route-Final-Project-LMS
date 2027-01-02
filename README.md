# Route LMS Backend

REST-only Learning Management System backend for Route Academy built with **Java 21**, **Spring Boot 3.4.5**, **Oracle Database**, and **Redis**.

---

## 1. Project Overview

Route LMS provides a backend API where admins manage instructors, cohorts, and reports; instructors create and publish courses, add lessons, and grade assignments; and students register, enroll in cohorts, track lesson progress, submit assignments, and earn verifiable certificates.

## 2. Architecture

```text
                       ┌──────────────────────────┐
                       │   REST Client / Swagger  │
                       │    / Postman Collection  │
                       └───────┬──────────┬───────┘
                               │          │
              JWT / Public     │          │ JWT (shared secret)
                               ▼          ▼
                ┌──────────────────┐   ┌──────────────────────────┐
                │   lms-service    │   │   notification-service   │
                │    (Port 8080)   │──▶│       (Port 8081)        │
                │  Spring Boot 3.4 │   │  POST /internal/...      │
                └───┬──────────┬───┘   │  (X-Internal-Key, async) │
                    │          │       └────────────┬─────────────┘
        @Cacheable  │          │ Spring Data JPA    │ Spring Data JPA
        (courses,   ▼          ▼                    ▼
         10m TTL) ┌─────┐  ┌──────────────────────────────────────┐
                  │Redis│  │     Oracle 23ai / 26ai Free (1521)   │
                  │6379 │  │  ┌──────────────┐  ┌──────────────┐  │
                  └─────┘  │  │  LMS Schema  │  │NOTIFY Schema │  │
                           │  │ (11 tables + │  │(notifications│  │
                           │  │ report view) │  │ scalar userId│  │
                           │  └──────────────┘  └──────────────┘  │
                           └──────────────────────────────────────┘
```

### Entity Relationship Diagram (ERD)
![Route LMS ERD](docs/erd.png)

The system consists of **two independent Spring Boot microservices**:

| Service | Port | Oracle Schema | Responsibility |
| :--- | :--- | :--- | :--- |
| `lms-service` | `8080` | `LMS` | Authentication, users, courses, lessons, tags, cohorts, enrollments, progress, assignments, submissions, grading, certificates, reports |
| `notification-service` | `8081` | `NOTIFY` | Independent notification storage and user notification read APIs (`X-Internal-Key` + shared JWT secret) |

- Clients communicate with `lms-service` for all LMS operations and with `notification-service` to read/mark their notifications.
- `lms-service` dispatches notification events to `notification-service` over HTTP; no cross-schema database access or cross-schema foreign keys exist.

## 3. Technology Stack

- **Language & Runtime:** Java 21, Spring Boot 3.4.5, Maven
- **Web & Validation:** Spring Web, Jakarta Bean Validation (`@Valid`, custom `@EgyptianMobile`)
- **Persistence:** Spring Data JPA / Hibernate (`ddl-auto=validate`), Oracle Database (`ojdbc11`), H2 (isolated unit/integration test profile)
- **Security:** Spring Security (stateless), BCrypt, JWT (`jjwt 0.12.6`)
- **Caching:** Spring Cache + Redis (`courses` cache, 10-minute TTL)
- **Docs & Tooling:** Springdoc OpenAPI / Swagger UI, Lombok, SLF4J, JUnit 5, Mockito, MockMvc, Docker, Docker Compose, GitHub Actions

## 4. Repository Structure

```text
route-lms-backend/
├── lms-service/            # Core LMS microservice (Port 8080, Oracle schema: LMS)
├── notification-service/   # Notification microservice (Port 8081, Oracle schema: NOTIFY)
├── database/init/          # Oracle SQL initialization scripts (01-04)
├── docs/                   # Audit, Phase 8 readiness, implementation notes, SQL evidence
├── postman/                # Postman collection and environment
├── scripts/                # Local PowerShell run helpers
├── .github/workflows/      # GitHub Actions CI (tests + Docker builds)
├── docker-compose.yml      # Full stack: Oracle Free, Redis, lms-service, notification-service
├── .env.example            # Safe environment variable template
└── PROJECT_REQUIREMENTS.md # Reconciled requirements & phase tracker
```

## 5. Database Architecture

- **Oracle Database:** Single Oracle container with two isolated users/schemas initialized by `database/init/`:
  1. `01-create-users.sql`: Creates `lms` and `notify` users in `FREEPDB1` with minimal schema privileges.
  2. `02-lms-schema.sql`: Creates the 10 core LMS tables + `course_tags` join table, constraints, and `idx_enrollments_cohort_status`.
  3. `03-notification-schema.sql`: Creates `notifications` in `NOTIFY` (`user_id` is a plain `NUMBER(19)` scalar with no FK to `lms.users`).
  4. `04-report-view.sql`: Creates `cohort_report_view` in `LMS`.
- **Schema Validation:** Both services enforce `spring.jpa.hibernate.ddl-auto=validate`.

## 6. Running the Project

### Prerequisites
- Java 21 JDK (`temurin-21`) and Maven 3.9+ (for local runs/builds)
- Docker & Docker Compose (for containerized stack)
- Or local Oracle Database 23ai/26ai Free (`localhost:1521/FREEPDB1`) + local Redis (`localhost:6379`)

### Environment Configuration
Copy `.env.example` to `.env` (never commit `.env`) and set credentials/secrets:
- `LMS_DB_PASSWORD`, `NOTIFY_DB_PASSWORD`, `JWT_SECRET`, `INTERNAL_API_KEY`, `CORS_ALLOWED_ORIGINS`

### Docker Compose & Windows Local Setup Guide

`docker-compose.yml` is designed for **self-contained full-stack deployment**: it starts `oracle-db` (`gvenzl/oracle-free:23-slim-faststart`, port `1521`), `redis` (`redis:7-alpine`, port `6379`), `lms-service` (`8080`), and `notification-service` (`8081`) on an isolated `route-lms-net` bridge network, with `lms-service` waiting for healthy `oracle-db` and `redis`, and `notification-service` waiting for healthy `oracle-db`.

#### Mode 1 — Full Containerized Stack (Clean Host where Port 1521 is Free)
```bash
cp .env.example .env
# Edit .env with strong ORACLE_SYS_PASSWORD, LMS_DB_PASSWORD, NOTIFY_DB_PASSWORD, JWT_SECRET, INTERNAL_API_KEY
docker compose config --quiet        # Safe: validates YAML & env substitution only
docker compose up --build -d         # Starts Oracle, Redis, lms-service, notification-service
docker compose ps                    # Check service health
docker compose stop lms-service notification-service redis  # Safe: stops containers without deleting volumes
```
> **WARNING — Data Preservation:** Never run `docker compose down -v` unless you intentionally want to delete the `oracle_data` and `redis_data` volumes.

#### Mode 2 — Windows Local Development (When Local Oracle 26ai Already Uses Port 1521)
If Oracle AI Database 26ai Free is already installed as a Windows service on `localhost:1521/FREEPDB1`, **do not stop or reconfigure your Windows Oracle service** and do not start `docker-compose.yml`'s `oracle-db` container on port `1521` (which would cause a port conflict). You have two safe options:
- **Full Docker stack with isolated Oracle port (`127.0.0.1:1522`):** Create an untracked `docker-compose.local.yml` override (`ports: !override ["127.0.0.1:1522:1521"]`) as documented in [docs/deployment/LOCAL_DOCKER_SETUP.md](docs/deployment/LOCAL_DOCKER_SETUP.md).
- **Hybrid local run (Windows Oracle on `1521` + Docker Redis on `6379`):**
1. Start only Redis via Docker: `docker run -d --name route-lms-redis -p 6379:6379 redis:7-alpine`
2. Run both Spring Boot services locally against `localhost:1521/FREEPDB1` and `localhost:6379`:
```powershell
# PowerShell helper (sets Java 21 + loads .env)
.\scripts\run-local.ps1 -Service notification
.\scripts\run-local.ps1 -Service lms
```
3. To stop only the Redis helper container safely: `docker stop route-lms-redis && docker rm route-lms-redis`.

In `dev` profile, `DevDataSeeder` (`@PostConstruct`) seeds 1 admin (`admin@route.com`), 2 instructors (`instructor1@route.com`, `instructor2@route.com`), 5 students (`student1@route.com`..`student5@route.com`), 3 published courses (3 lessons each), and 1 open cohort (password: `RoutePass123`).

## 7. API Documentation (Swagger UI)

- **`lms-service`:** `http://localhost:8080/swagger-ui.html` (OpenAPI JSON: `/v3/api-docs`)
- **`notification-service`:** `http://localhost:8081/swagger-ui.html` (OpenAPI JSON: `/v3/api-docs`)

## 8. Implemented Endpoints (Phases 1–11)

| Method | Endpoint | Required Role | Description | Service |
| :--- | :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/auth/register` | Public | Register a new `STUDENT` account | `lms-service` |
| `POST` | `/api/v1/auth/login` | Public | Authenticate and issue 60-min JWT (429 after 5 failed attempts in 15m) | `lms-service` |
| `GET` | `/api/v1/users/me` | Authenticated | Get current authenticated user profile | `lms-service` |
| `POST` | `/api/v1/admin/users` | `ADMIN` | Create an `INSTRUCTOR` account | `lms-service` |
| `POST` | `/api/v1/courses` | `INSTRUCTOR`, `ADMIN` | Create a course in `DRAFT` status | `lms-service` |
| `PUT` | `/api/v1/courses/{id}` | Course Instructor, `ADMIN` | Update non-archived course and evict cache | `lms-service` |
| `POST` | `/api/v1/courses/{id}/lessons` | Course Instructor, `ADMIN` | Add a lesson with unique `orderIndex` and evict cache | `lms-service` |
| `PATCH` | `/api/v1/courses/{id}/publish` | Course Instructor, `ADMIN` | Publish `DRAFT` course with >= 1 lesson and evict cache | `lms-service` |
| `PATCH` | `/api/v1/courses/{id}/archive` | Course Instructor, `ADMIN` | Archive `PUBLISHED` course and evict cache | `lms-service` |
| `GET` | `/api/v1/courses` | Authenticated | List `PUBLISHED` courses (`q`, `level`, `tag`, `page`, `size<=50`, `sort`) | `lms-service` |
| `GET` | `/api/v1/courses/{id}` | Authenticated | Get course details with ordered lessons (cached 10 min; lesson `content` filtered to `null` for non-enrolled/unauthorized callers) | `lms-service` |
| `POST` | `/api/v1/admin/cohorts` | `ADMIN` | Open a cohort for a `PUBLISHED` course | `lms-service` |
| `PATCH` | `/api/v1/admin/cohorts/{id}/status` | `ADMIN` | Transition cohort status (`OPEN->IN_PROGRESS\|CANCELLED`, `IN_PROGRESS->CANCELLED`) | `lms-service` |
| `POST` | `/api/v1/admin/cohorts/{id}/close` | `ADMIN` | Atomically grade active enrollments, issue certificates, and complete cohort | `lms-service` |
| `POST` | `/api/v1/cohorts/{id}/enrollments` | `STUDENT` | Atomic enrollment checking 4 rules in order + `EnrollmentConfirmed` event | `lms-service` |
| `DELETE` | `/api/v1/enrollments/{id}` | Owning `STUDENT` | Soft-withdraw (`WITHDRAWN`) if cohort is not `COMPLETED` | `lms-service` |
| `GET` | `/api/v1/enrollments/me` | `STUDENT` | List student's enrollments with real `progressPercentage` | `lms-service` |
| `GET` | `/api/v1/admin/cohorts/{id}/enrollments` | `ADMIN`, Course Instructor | Paginated cohort student roster | `lms-service` |
| `GET` | `/api/v1/cohorts/{id}/leaderboard` | Cohort `STUDENT`, Course Instructor | Top 10 students sorted in Java (`finalGrade` desc, `fullName` asc) | `lms-service` |
| `POST` | `/api/v1/enrollments/{id}/lessons/{lessonId}/complete` | Owning `STUDENT` | Idempotently mark lesson completed (`200 OK`) | `lms-service` |
| `POST` | `/api/v1/cohorts/{id}/assignments` | Course Instructor | Create an assignment with `REJECT_LATE` or `FIXED_PENALTY` policy | `lms-service` |
| `POST` | `/api/v1/assignments/{id}/submissions` | Active Cohort `STUDENT` | Submit an assignment (Strategy/Factory late policy enforcement) | `lms-service` |
| `GET` | `/api/v1/submissions/{id}` | Owning `STUDENT`, Course Instructor, `ADMIN` | View submission details (`404` to unauthorized users) | `lms-service` |
| `PUT` | `/api/v1/submissions/{id}/grade` | Course Instructor | Grade submission, compute `finalScore`, and dispatch `SubmissionGraded` (rejects with `409 COHORT_ALREADY_COMPLETED` after cohort closure) | `lms-service` |
| `GET` | `/api/v1/certificates/verify/{code}` | Public | Verify a certificate publicly by its 8-character code | `lms-service` |
| `GET` | `/api/v1/admin/reports/cohorts?minEnrollments=5` | `ADMIN` | Read-only `@Immutable` JPA view (`CohortReportView`) report with `@Query` (`:minEnrollments`, sorted by `averageFinalGrade` desc, NULLs last) | `lms-service` |
| `POST` | `/internal/notifications` | Internal (`X-Internal-Key`) | Receive sealed internal notification events (`ENROLLMENT_CONFIRMED`, `SUBMISSION_GRADED`, `CERTIFICATE_ISSUED`) | `notification-service` |
| `GET` | `/api/v1/notifications` | Authenticated | Paginated notifications for current user (`unreadOnly` filter) | `notification-service` |
| `GET` | `/api/v1/notifications/unread-count` | Authenticated | Unread notification count for current user | `notification-service` |
| `PATCH` | `/api/v1/notifications/{id}/read` | Owning User | Mark notification as read (404 for non-owners) | `notification-service` |

### Cohort Report Endpoint Details (`GET /api/v1/admin/reports/cohorts`)
- **Authorization:** `ADMIN` only (`401 UNAUTHORIZED` without token, `403 FORBIDDEN` for `STUDENT` and `INSTRUCTOR`).
- **Query Parameter:** `minEnrollments` (required integer `>= 1`; missing, non-numeric, `0`, or negative returns `400 VALIDATION_ERROR`).
- **Response:** Returns `ApiResponse<List<CohortReportResponse>>` (empty array `[]` when no cohorts meet the threshold), sorted by `averageFinalGrade DESC NULLS LAST, cohortId ASC`:

```json
{
  "success": true,
  "data": [
    {
      "cohortId": 10,
      "courseTitle": "Spring Boot Mastery",
      "cohortName": "Spring Boot - Feb 2027",
      "enrolledCount": 12,
      "passedCount": 10,
      "averageFinalGrade": 88.50
    }
  ],
  "timestamp": "2027-04-01T12:00:00Z"
}
```

## 9. Testing

### Unit & Slice Tests (No Docker Required)
```bash
cd lms-service && mvn clean test -B
cd ../notification-service && mvn clean test -B
```

### Real Oracle & Redis Testcontainers Integration Tests (Requires Docker)
```bash
cd lms-service && mvn test-compile failsafe:integration-test failsafe:verify -B
cd ../notification-service && mvn test-compile failsafe:integration-test failsafe:verify -B
```

### Full Suite (Unit + Testcontainers Integration Tests)
```bash
cd lms-service && mvn clean verify -B
cd ../notification-service && mvn clean verify -B
```

See [docs/PHASE_12_1_TESTCONTAINERS.md](docs/PHASE_12_1_TESTCONTAINERS.md) for Oracle 23ai Free vs local 26ai Free notes, container lifecycle, and troubleshooting.

## 10. Important Technical Decisions

- **Stateless JWT & BCrypt:** Tokens signed with HMAC-SHA (`jjwt 0.12.6`, 60-minute lifetime); passwords hashed with `BCryptPasswordEncoder`.
- **Why CSRF is disabled:** The API is stateless and authenticates with a `Bearer` token in the `Authorization` header rather than cookies.
- **Lesson Content Authorization & Shared Cache Isolation:** `CourseCacheService.getCourseDetails(id)` caches the full unredacted `CourseDetailsResponse` under `courses::{id}`. `CourseService.getCourseDetails(id, userEmail)` filters after cache lookup: `ADMIN`, the owning instructor, or a `STUDENT` with an eligible enrollment (`ACTIVE`, `PASSED`, `FAILED` in a non-`CANCELLED` cohort) sees full lesson content; all other authenticated users receive newly constructed records with `content = null`. User-specific responses are never stored in Redis.
- **Single-Query Course Details Fix:** `Course.lessons` uses `Set<Lesson>` (`LinkedHashSet` with `@OrderBy("orderIndex ASC")`), allowing `CourseRepository.findByIdWithDetails` (`JOIN FETCH c.instructor LEFT JOIN FETCH c.tags LEFT JOIN FETCH c.lessons`, without SQL `DISTINCT` to avoid Oracle `ORA-22848` on `CLOB` columns) to load the full course graph in **1 SQL SELECT** (verified on real Oracle 23ai Free and H2). Listing uses `@EntityGraph(attributePaths = "instructor")`.
- **Transaction-Aware Redis Cache Eviction:** `CacheConfig` enables `.transactionAware()` on `RedisCacheManager` so `@CacheEvict` executes only after DB commit; rolled-back transactions do not evict cached entries.
- **Score Precision Decision (`NUMBER(12,2)`):** `LMS.SUBMISSIONS.SCORE` and `FINAL_SCORE` intentionally remain `NUMBER(12,2)` because `LMS.ASSIGNMENTS.MAX_SCORE` is `NUMBER(10)` (up to `9,999,999,999`), which would overflow `NUMBER(5,2)`. Non-negative `CHECK` constraints (`score >= 0`, `final_score >= 0`) and `0..100` grade constraints (`enrollments.final_grade`, `certificates.final_grade`) are enforced in Oracle.
- **Database Initialization & Non-Destructive Migrations:** Fresh Oracle volumes initialize from `database/init/`. Existing databases must apply non-destructive migration scripts under `database/migrations/` (e.g., `database/migrations/V2__constraints_and_boolean_migration.sql`) rather than running `docker compose down -v`.
- **Completed-Cohort Regrading Guard:** `SubmissionService.gradeSubmission` rejects grading/regrading with HTTP `409 Conflict` (`COHORT_ALREADY_COMPLETED`) after cohort completion.
- **Safe Production Admin Bootstrap:** `ProdAdminBootstrapRunner` (`@Profile("prod")`) provisions an initial `ADMIN` from `ADMIN_EMAIL` and `ADMIN_PASSWORD` only when both are set, no `ADMIN` exists, and the email is unused (never silently promotes accounts or logs secrets).
- **Cloud Deployment Guide:** See [docs/DEPLOYMENT.md](docs/DEPLOYMENT.md) for the complete Linux (>= 4 GB RAM) deployment runbook. No public Swagger URL is published until live cloud deployment is verified.
- **N+1 Problem in Course Details & Single-Query Fix:**
  - *Why it occurred:* `Course.instructor`, `Course.tags`, and `Course.lessons` are `LAZY`, causing 4 queries on naive `findById` mapping (and `1 + N` instructor queries on listing).
  - *How it was fixed:* `Course.lessons` uses `Set<Lesson>` (`LinkedHashSet` with `@OrderBy("orderIndex ASC")`) so `CourseRepository.findByIdWithDetails` (`JOIN FETCH c.instructor LEFT JOIN FETCH c.tags LEFT JOIN FETCH c.lessons`, without SQL `DISTINCT` to avoid Oracle `ORA-22848` on `CLOB` columns) loads the full course graph in **1 SQL SELECT** (verified on real Oracle 23ai Free in `OraclePersistenceAndReportIT` and on H2 in `CourseQueryAndCacheIntegrationTest`). Listing uses `@EntityGraph(attributePaths = "instructor")`.
  - *Captured SQL (`CourseQueryAndCacheIntegrationTest`, [docs/evidence/n-plus-1-sql.log](docs/evidence/n-plus-1-sql.log)):*

  Before (4 statements):
  ```sql
  select c1_0.id,c1_0.created_at,c1_0.description,c1_0.instructor_id,c1_0.course_level,c1_0.prerequisite_id,c1_0.status,c1_0.title,c1_0.updated_at from courses c1_0 where c1_0.id=?
  select u1_0.id,u1_0.created_at,u1_0.email,u1_0.full_name,u1_0.password,u1_0.phone,u1_0.role from users u1_0 where u1_0.id=?
  select t1_0.course_id,t1_1.id,t1_1.name from course_tags t1_0 join tags t1_1 on t1_1.id=t1_0.tag_id where t1_0.course_id=?
  select l1_0.course_id,l1_0.id,l1_0.content,l1_0.duration_minutes,l1_0.order_index,l1_0.title from lessons l1_0 where l1_0.course_id=? order by l1_0.order_index
  ```

  After (1 statement — no SQL `DISTINCT` for Oracle `CLOB` compatibility; Hibernate 6 deduplicates root entities in memory):
  ```sql
  select c1_0.id,c1_0.created_at,c1_0.description,c1_0.instructor_id,i1_0.id,i1_0.created_at,i1_0.email,i1_0.full_name,i1_0.password,i1_0.phone,i1_0.role,l1_0.course_id,l1_0.id,l1_0.content,l1_0.duration_minutes,l1_0.order_index,l1_0.title,c1_0.course_level,c1_0.prerequisite_id,c1_0.status,t1_0.course_id,t1_1.id,t1_1.name,c1_0.title,c1_0.updated_at from courses c1_0 join users i1_0 on i1_0.id=c1_0.instructor_id left join course_tags t1_0 on c1_0.id=t1_0.course_id left join tags t1_1 on t1_1.id=t1_0.tag_id left join lessons l1_0 on c1_0.id=l1_0.course_id where c1_0.id=? order by l1_0.order_index
  ```
- **Why Course Details are Cached & Not Course Lists:** Course details are read frequently by `id` and evicted cleanly with `@CacheEvict(value = "courses", key = "#id")`. Course listings depend on combinations of `q`, `level`, `tag`, `page`, `size`, and `sort`, making cache key explosion and invalidation complex.
- **Database-per-Service & What Happens When `notification-service` Is Down:** `lms-service` and `notification-service` own strictly isolated Oracle schemas (`LMS` and `NOTIFY`) with zero cross-schema foreign keys. Outbound notifications (`ENROLLMENT_CONFIRMED`, `SUBMISSION_GRADED`, `CERTIFICATE_ISSUED`) run inside `@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)` via Java's `HttpClient` on virtual threads with a 5-second timeout and `Semaphore(5)` concurrency cap. If `notification-service` is down, slow, or returns an HTTP error, `NotificationClient` logs a `WARN` with the event metadata and returns normally—enrolling, grading, and closing a cohort still commit and succeed without blocking or rolling back.
- **AOP Slow-Method Logging:** `SlowServiceMethodAspect` logs a `WARN` with method signature and duration whenever any service method under `com.route.lms..service..*` exceeds `500 ms` (never logging arguments, passwords, or tokens).
- **SQL Injection Prevention in Reports (`@Query` + `:minEnrollments` Named Parameter):** When an application builds SQL or JPQL by concatenating untrusted user input directly into the query string (e.g., `"... WHERE r.enrolledCount >= " + minEnrollments`), an attacker can inject query syntax (such as `0 OR 1=1`) that alters the intended query structure and causes unauthorized data access or unintended database behavior. The cohort report endpoint prevents this class of injection by mapping `cohort_report_view` to a read-only `@Immutable` JPA entity (`CohortReportView`) and binding `:minEnrollments` as a named parameter in a fixed Spring Data JPA `@Query`, which Hibernate compiles into a parameterized JDBC `PreparedStatement` so the database driver treats the value strictly as data rather than executable SQL syntax.

## 11. Bonus Features (Phase 12)

- **Implemented:**
  - **Bonus 7 — Testcontainers (+5 Points):** Real Oracle 23ai Free (`gvenzl/oracle-free:23-slim-faststart`, `ddl-auto=validate`) and Redis 7 (`redis:7-alpine`) integration tests for `lms-service` (`OraclePersistenceAndReportIT`, `RedisCacheIntegrationIT`, `FullJourneyTestcontainersIT`, `OracleV2MigrationIT`, `OracleV3MigrationIT`, `LastSeatConcurrencyTestcontainersIT`) and `notification-service` (`OracleNotificationIT`, `OracleNotifyV2MigrationIT`), running automatically in GitHub Actions.
  - **Bonus 5 — Last-Seat Protection (+5 Points):** `@Version` optimistic locking on `Cohort` (`cohorts.version NUMBER(19) DEFAULT 0 NOT NULL`, `V3__cohort_optimistic_locking_version.sql`) with `LockModeType.OPTIMISTIC_FORCE_INCREMENT` inside `EnrollmentTransactionService` and a non-transactional max-1 retry facade in `EnrollmentService`; proven with 10 concurrent threads on 1 free seat against real Oracle 23ai Free (`1` success, `9` `409 COHORT_FULL`, `1` persisted `ACTIVE` enrollment).
- **Planned (Upcoming Phase 12 Sub-Phases):**
  1. Email Notifications (Spring Mail + MailHog — Phase 12.3)
  2. AI Assistant (`assistant-service`, port 8082, Spring AI — Phase 12.4)
  3. Separate Auth Service (`auth-service`, port 8083 — Phase 12.5)
  4. Refresh Tokens (`/api/v1/auth/refresh`, `/api/v1/auth/logout` — Phase 12.6)
  5. API Gateway (Spring Cloud Gateway — Phase 12.7)

## 12. Deployment Status, Cloud Readiness Checklist & Live Demo Guide

- **Cloud Deployment:** **Not completed** (deployment VM / cloud hosting credentials are not currently available).
- **Public Swagger UI:** **Not available yet** (no public URL fabricated).
- **Verified Local Swagger UIs:**
  - `http://localhost:8080/swagger-ui.html` (`lms-service`)
  - `http://localhost:8081/swagger-ui.html` (`notification-service`)
- **Automated Tests (Local & CI):** Verified — `lms-service` (**292/292**) and `notification-service` (**9/9**) pass; both multi-stage non-root Docker images build in GitHub Actions CI.
- **Live Oracle 26ai Free (`localhost:1521/FREEPDB1`):** **Verified live** — `LMS.SUBMISSIONS.SCORE`/`FINAL_SCORE` migrated to `NUMBER(12,2)`; both `lms-service` (`LMS`, including `@Immutable CohortReportView`) and `notification-service` (`NOTIFY`) booted cleanly with `spring.jpa.hibernate.ddl-auto=validate`; live `GET /api/v1/admin/reports/cohorts?minEnrollments=1` verified via JPA against real `LMS.COHORT_REPORT_VIEW`.
- **Live Redis 7 (`redis:7-alpine` + `lms-service:8080`):** **Verified live** — 1st `GET /api/v1/courses/1` created Redis key `courses::1` with `TTL=600`; 2nd call hit cache; `PUT /api/v1/courses/1` evicted `courses::1` cleanly.
- **Live Inter-Service HTTP (`lms-service:8080` → `notification-service:8081`):** **Verified live** — `POST /internal/notifications` without `X-Internal-Key` returned `401`; real student enrollment triggered `EnrollmentConfirmedListener` (`AFTER_COMMIT`) → `NotificationClient` (virtual thread) → HTTP dispatch to `notification-service:8081` → persisted in `NOTIFY.NOTIFICATIONS`.
- **Docker Compose:** `docker compose config` validated (exit 0). Full local `docker compose up` was **not** executed because the local Windows Oracle service occupies host port `1521` (preserved untouched).

### Cloud Deployment Readiness Checklist
- [ ] Cloud hosting provider selected (4 GB+ RAM VM, e.g., Oracle Cloud / AWS EC2)
- [ ] VM / container hosting provisioned
- [ ] Oracle hosting and connectivity planned (`oracle-db` container or managed Oracle)
- [ ] Redis hosting planned (`redis` container or managed Redis)
- [ ] Production environment variables and secrets configured securely in `.env` (`SPRING_PROFILES_ACTIVE=prod`)
- [ ] Network/firewall rules configured (expose `8080`/`8081` only; keep `1521` and `6379` private)
- [ ] Both services deployed via `docker compose up --build -d`
- [ ] Service health checks verified (`docker compose ps`)
- [ ] Swagger endpoints publicly reachable and URLs recorded in `README.md`
- [x] Database initialization scripts & `ddl-auto=validate` verified (live local Oracle 26ai)
- [ ] Production logs and monitoring checked
- [ ] End-to-end cloud smoke tests completed

### Live Demo Flow (Postman)
Import `postman/Route-LMS.postman_collection.json` and `postman/Route-LMS.postman_environment.json`, run **Login** (auto-saves `accessToken`), then walk through Folders 1–11 (Register → Courses → Cohorts → Enrollments → Progress → Assignments → Submissions → Grading → Cohort Closure → Public Certificate Verification → Leaderboard → Admin JPA Report).
