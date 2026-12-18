# Pre-Phase 8 Repository Audit

**Authoritative Source:** `Route LMS — Spring Boot Final Project` (Nov 27, 2026)  
**Baseline Commit:** `dede61b08a95aa04d4accd0a5b898f7e903d0cfa` (`main`)  
**Audit Branch:** `chore/pre-phase-8-alignment`

---

## 1. Architecture & Services Compliance

| Section / ID | Official Assignment Requirement | Current Location | Status | Evidence | Mandatory / Optional | Required Correction |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **Overview / Arch** | Two mandatory Spring Boot services: `lms-service` (8080) and `notification-service` (8081) | `lms-service/`, `notification-service/` | **Fully implemented & verified** | Both Maven modules compile, pass tests, and boot against local Oracle 23.26 | Mandatory | None (reconciled `PROJECT_REQUIREMENTS.md` which previously referenced `assistant-service`) |
| **Database Isolation** | Separate Oracle schemas (`LMS`, `NOTIFY`), no cross-schema FKs, `Notification.userId` is plain `Long` | `database/init/01-create-users.sql`, `03-notification-schema.sql`, `Notification.java` | **Fully implemented & verified** | Verified SQL scripts + `Notification.userId` scalar `Long` | Mandatory | None |
| **Task 1 — Setup** | Java 21, Spring Boot 3.4+, `dev` & `prod` profiles, Swagger UI, `@PostConstruct` dev seeder | `pom.xml`, `application*.yml`, `OpenApiConfig.java`, `DevDataSeeder.java` | **Fully implemented & verified** | Both services boot on `dev`, Swagger `/swagger-ui.html` returns `200`, `DevDataSeeder` seeds 1 admin, 2 instructors, 5 students, 3 courses, 1 open cohort | Mandatory | None |

---

## 2. Database Foundation (`database/init/`)

| Section / ID | Official Assignment Requirement | Current Location | Status | Evidence | Mandatory / Optional | Required Correction |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **Task 2 — Schema** | Manual SQL scripts + `ddl-auto=validate`, identity PKs, FK/UNIQUE/NOT NULL/CHECK constraints | `database/init/02-lms-schema.sql`, `03-notification-schema.sql` | **Fully implemented & verified** | Both services start with `ddl-auto=validate` against local Oracle 23.26 | Mandatory | None |
| **Enrollment Index** | Index on `enrollments(cohort_id, status)` | `database/init/02-lms-schema.sql` | **Fully implemented & verified** | `CREATE INDEX idx_enrollments_cohort_status ON enrollments (cohort_id, status);` | Mandatory | None |
| **Report View** | `cohort_report_view` joining cohorts, courses, enrollments | `database/init/04-report-view.sql` | **Partially implemented** | SQL view exists in Oracle (`COHORT_REPORT_VIEW`); JPA `@Immutable` entity & endpoint pending Phase 9 | Mandatory | Implement in Phase 9 |
| **ERD** | `docs/erd.png` | `docs/` | **Missing** | `docs/erd.png` not yet present | Mandatory | Add final ERD diagram before final submission |

---

## 3. Core Functional Phases (Phases 4–10)

| Phase / Task | Official Assignment Requirement | Current Location | Status | Evidence | Mandatory / Optional | Required Correction |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **Task 3 — Auth & Users (Phase 4)** | Register (`STUDENT`), Login (60m JWT), Lockout (5 fails / 15m -> `429`), `/users/me`, Admin create instructor | `auth/`, `user/`, `security/` | **Fully implemented & verified** | `AuthServiceTest`, `LoginAttemptServiceTest`, `JwtServiceTest`, `AuthControllerTest`, `UserControllerTest` pass + live Oracle auth tested | Mandatory | None (note: endpoint is `/api/v1/users/instructors`) |
| **Task 4 — Course Catalog (Phase 5)** | Course CRUD, Lessons, Tags, Publish/Archive, Search/Filter/Page/Sort, N+1 fix, Redis cache (`courses`, 10m) | `course/`, `lesson/`, `tag/`, `CacheConfig.java` | **Implemented (Redis unverified live)** | `CourseServiceTest`, `CourseListingIntegrationTest`, `CourseControllerTest`, `CourseQueryAndCacheIntegrationTest` pass; N+1 SQL captured in `docs/evidence/n-plus-1-sql.log`; test profile uses `simple` cache | Mandatory | Verify live Redis caching once Redis is running locally |
| **Task 5 — Cohorts & Enrollment (Phase 6)** | Open cohort, status transitions, 4-rule atomic enroll, `EnrollmentConfirmed` Observer, withdraw, my enrollments, roster | `cohort/`, `enrollment/` | **Fully implemented & verified** | `CohortServiceTest`, `EnrollmentServiceTest`, `CohortControllerTest`, `EnrollmentControllerTest` pass | Mandatory | None |
| **Task 6 — Lesson Progress (Phase 7)** | Idempotent `POST /enrollments/{id}/lessons/{lessonId}/complete`, real `progressPercentage` in `/enrollments/me` | `progress/` | **Fully implemented & verified** | `LessonProgressServiceTest`, `LessonProgressControllerTest`, `LessonProgressIntegrationTest` pass | Mandatory | None |
| **Task 7 — Assignments, Submissions & Grading (Phase 8)** | Create assignment, submit with Strategy+Factory (`REJECT_LATE`/`FIXED_PENALTY`), grade, view (404 hiding), `GradeCalculator` TDD | `assignment/entity/`, `submission/entity/` | **Partially implemented (scaffolding only)** | Entities, enums, repos, and SQL tables exist; DTOs, services, controllers, Strategy/Factory, `GradeCalculator` missing | Mandatory | Implement in Phase 8 |
| **Task 8 & 9 — Close Cohort, Certificates, Leaderboard, Reports (Phase 9)** | Close cohort tx, Certificate Builder + `CertificateIssued`, public verify, Java Comparator leaderboard, `cohort_report_view` | `certificate/entity/`, `04-report-view.sql` | **Partially implemented (scaffolding only)** | `Certificate` entity/repo/table and `cohort_report_view` SQL exist; services/controllers missing | Mandatory | Implement in Phase 9 |
| **Task 10 — Notification Service & Async Integration (Phase 10)** | `GET /notifications`, `/unread-count`, `/{id}/read`, `InternalKeyFilter` exist; `POST /internal/notifications` (sealed interface + switch) & `lms-service` `HttpClient` virtual-thread sender missing | `notification-service/`, `lms-service/` | **Partially implemented** | `NotificationController`, `InternalKeyFilter`, `NotificationSecurityTest` pass; internal ingestion & LMS async publisher pending | Mandatory | Implement in Phase 10 |

---

## 4. Security, Cross-Cutting, Docker, CI & Deliverables

| Section / ID | Official Assignment Requirement | Current Location | Status | Evidence | Mandatory / Optional | Required Correction |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **Task 11 — Security & Validation** | Stateless JWT, `@PreAuthorize`, CORS, CSRF disabled, `@Valid`, `@EgyptianMobile`, unified `ErrorResponse` | `security/`, `common/validation/`, `GlobalExceptionHandler.java` | **Fully implemented & verified** | `SecurityConfigTest`, `AuthControllerTest`, `CourseControllerTest`, `EnrollmentControllerTest` | Mandatory | None |
| **Task 11 — AOP Slow Method Aspect** | Log any service method taking `> 500 ms` with name and duration | `lms-service/` | **Missing** | `spring-boot-starter-aop` is in `pom.xml`, no aspect class yet | Mandatory | Add AOP aspect in Phase 10 |
| **Task 13 — Dockerfiles** | Multi-stage Dockerfile running as non-root user | `lms-service/Dockerfile`, `notification-service/Dockerfile` | **Partially implemented** | Multi-stage JAR build present, but runtime stage runs as `root` | Mandatory | Add non-root user (`USER app`) in both Dockerfiles (fixed in this alignment) |
| **Task 13 — Docker Compose** | Oracle Free + volume + init scripts + Redis + both services | `docker-compose.yml` | **Implemented (Docker not run locally)** | `docker-compose.yml` verified by inspection; `docker` CLI not installed on local machine | Mandatory | Verify via `docker compose up` in Docker-capable environment |
| **Task 13 — GitHub Actions CI** | Run on push to `main`: build, run tests for both services, build both Docker images | `.github/workflows/ci.yml` | **Partially implemented** | Runs `mvn clean test -B`, missing Docker image builds | Mandatory | Add Docker build steps for both services (fixed in this alignment) |
| **Submission — Postman Collection** | Postman collection + environment with auto-saved JWT token | `postman/` | **Missing** | Only `.gitkeep` / empty globals present | Mandatory | Create `Route-LMS.postman_collection.json` and `Route-LMS.postman_environment.json` (fixed in this alignment) |
| **Bonus 1–7** | API Gateway, Refresh Tokens, Auth Service, AI Assistant (`assistant-service`), Optimistic Locking, Email, Testcontainers | Not implemented | **Optional bonus** | None implemented | Optional | Keep out of core scope until mandatory phases complete |
