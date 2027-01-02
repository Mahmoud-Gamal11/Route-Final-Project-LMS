# Route LMS — Implementation Notes

This document records technical decisions, Oracle compatibility adjustments, and deviations from the initial Class Diagram / ERD discovered during Phase 3 implementation. These notes will be used to synchronize the final UML diagrams and ERD after implementation.

---

## 1. Oracle Database & Hibernate Compatibility Decisions

### 1.1 Boolean Column Mapping (`NUMBER(1)` vs Oracle Native `BOOLEAN`)
- **Context:** Oracle AI Database 23ai/26ai supports native SQL `BOOLEAN`, and the requirements table lists `boolean -> BOOLEAN`.
- **Decision:** Mapped `Submission.late` (`is_late`) and `Notification.read` (`is_read`) to `NUMBER(1) DEFAULT 0 NOT NULL CHECK (... IN (0, 1))` in SQL, and `Boolean` in JPA entities with `@Convert(converter = org.hibernate.type.NumericBooleanConverter.class)`.
- **Reason:** Against Oracle Database 23.26 (`26ai Free`), Hibernate 6.6 `OracleDialect` with `ddl-auto=validate` expects native `BOOLEAN` (`Types#BOOLEAN`) for bare `Boolean` fields; adding `NumericBooleanConverter` aligns Hibernate validation with `NUMBER(1)` in both live Oracle 23ai/26ai and H2 test mode.

### 1.2 Oracle Reserved Keywords Avoided in Column Names
- `courses.course_level`: Used `course_level` instead of `level` because `LEVEL` is a reserved keyword in Oracle SQL (used in hierarchical `CONNECT BY` queries).
- `notifications.is_read`: Used `is_read` instead of `read` to avoid SQL reserved-word conflicts; Java field remains `read`.
- `submissions.is_late`: Used `is_late` in SQL; Java field remains `late`.

### 1.3 Database Initialization & Docker Credentials
- **Source of truth:** `database/init/` (`01-create-users.sql`, `02-lms-schema.sql`, `03-notification-schema.sql`, `04-report-view.sql`). Hibernate `ddl-auto` is strictly `validate`.
- **Docker Image:** `docker-compose.yml` uses `gvenzl/oracle-free:23-slim-faststart` (Oracle Database 23ai Free). Note that this container image is 23ai Free, not 26ai Free, and any local 26ai differences should be verified separately.
- **Credential Alignment:** `01-create-users.sql` uses the same development passwords as `.env.example` (`ChangeMeLmsPassword123` / `ChangeMeNotifyPassword123`) so Docker Compose environment variables match initialized Oracle users. Rotate these before any non-local deployment.

---

## 2. Architecture & Domain Scope Decisions

### 2.1 Strict Microservice & Schema Isolation
- `lms-service` (port `8080`, Oracle schema `LMS`) and `notification-service` (port `8081`, Oracle schema `NOTIFY`) share no Java modules, no JPA entities, and no repositories.
- `Notification.userId` is a plain `Long` scalar column with no foreign key to `lms.users` and no cross-schema privileges.

### 2.2 Deferred Bonus Attributes / Entities
- **Bonus 2 (`RefreshToken`)**: Excluded from Phase 3 core 10-entity foundation; will be added when full authentication/refresh-token endpoints are implemented if Bonus 2 is enabled.
- **Bonus 5 (`Cohort.version`)**: Excluded from Phase 3 core foundation; can be added later with `@Version` and an `ALTER TABLE cohorts ADD version NUMBER(19)`.
- **Bonus 4 (`Submission.aiFeedbackDraft`)**: Excluded from Phase 3 core foundation.

### 2.3 Notification Event Contract
- `NotificationService` and `NotificationController` (`GET /api/v1/notifications`, `GET /api/v1/notifications/unread-count`, `PATCH /api/v1/notifications/{id}/read`) plus `InternalKeyFilter` and `JwtAuthenticationFilter` are in place.
- The internal event ingestion endpoint (`POST /internal/notifications`) and `lms-service` HTTP event publisher will be added once both services' event contracts are finalized in the integration phase.

---

## 3. Phase 4 — Authentication, JWT Security & User Management

### 3.1 In-Memory Login Lockout (`LoginAttemptService`)
- Implemented `LoginAttemptService` using a thread-safe `ConcurrentHashMap` with atomic `compute` / `computeIfPresent` updates and an injectable `java.time.Clock` bean (`Clock.systemUTC()`).
- Tracks normalized (trimmed, lowercased) email addresses: 5 failed attempts within 15 minutes lock the account for 15 minutes (HTTP `429 TOO_MANY_REQUESTS`). Successful login clears the counter, and expired lockouts are cleared automatically.
- **Limitation:** This is an in-memory implementation; lockout counters reset when `lms-service` restarts and are not shared across multiple application instances.

### 3.2 Authentication & User Endpoints
- `POST /api/v1/auth/register` (public): Validates input (`@EgyptianMobile`, password complexity), hashes password with BCrypt, enforces `Role.STUDENT`, returns HTTP `201`, and rejects duplicate emails with HTTP `409`.
- `POST /api/v1/auth/login` (public): Authenticates via `AuthenticationManager` / `CustomUserDetailsService`, enforces `LoginAttemptService` lockout, returns a 60-minute signed JWT (`app.security.jwt.access-expiration-ms=3600000`), and returns identical `401` messages for unknown email or invalid password.
- `GET /api/v1/users/me` (authenticated): Reads principal from `SecurityContext` and returns `UserResponse` without password.
- `POST /api/v1/admin/users` (`@PreAuthorize("hasRole('ADMIN')")`, moved from legacy `/api/v1/users/instructors` during the Assignment Compliance Pass): Creates an `INSTRUCTOR` account with BCrypt-hashed password and returns HTTP `201`.

### 3.3 JWT Filter & Error Handling
- `JwtAuthenticationFilter` trims Bearer tokens and catches `JwtException`, `UsernameNotFoundException`, and `IllegalArgumentException` so invalid/expired/malformed tokens clear the `SecurityContext` and delegate to `RestAuthenticationEntryPoint` (`401`) instead of throwing unhandled exceptions.
- `GlobalExceptionHandler` handles `TooManyRequestsException` with HTTP `429` using the standard `ErrorResponse` JSON format.

---

## 4. Phase 5 — Course Catalog

- **No schema changes.** Existing `courses`, `tags`, `course_tags`, `lessons` tables and `uq_lessons_course_order` are used as-is; `ddl-auto=validate` unchanged.
- **Visibility:** all course routes require JWT (assignment: "all routes require JWT unless explicitly marked public"; course routes are not marked public). Non-published course details return `404` to anyone except the owner instructor or ADMIN.
- **ADMIN-created courses:** the ADMIN becomes the course's `instructor` (assignment: "its instructor is the logged-in user"). This deviates from the ERD note "instructor must have role INSTRUCTOR"; revisit if the grader expects ADMIN to pass an `instructorId`.
- **Cache placement:** `@Cacheable` lives in `CourseCacheService` (separate bean) so calls go through the Spring proxy. Eviction uses the identical `key = "#id"`.
- **Test cache manager:** `application-test.yml` sets `spring.cache.type=simple` because no Redis server is available in the unit-test JVM. dev/prod still use Redis. Live Redis behavior (serialization of `CourseDetailsResponse`, TTL) is **not yet verified**.
- **Title search:** `LIKE` uses an explicit escape character `\` and escapes `%`/`_` in user input. Without an explicit escape, Hibernate's H2 dialect emitted `escape ''`, which H2 in Oracle mode treats as NULL, so every search matched nothing.
- **N+1 evidence** (H2, from `CourseQueryAndCacheIntegrationTest`): `docs/evidence/n-plus-1-sql.log`.

---

## 5. Phase 6 — Cohorts & Enrollment

- **No schema changes.** Uses existing `cohorts` (`chk_cohorts_dates`, `chk_cohorts_capacity`, `chk_cohorts_status`) and `enrollments` (`uq_enrollments_student_cohort`, `idx_enrollments_cohort_status`). `ddl-auto=validate` unchanged.
- **Cohort Roster Security:** Added `GET /api/v1/admin/cohorts/*/enrollments` (`hasAnyRole("ADMIN", "INSTRUCTOR")`) before `/api/v1/admin/**` (`hasRole("ADMIN")`) in `SecurityConfig` so owning instructors can access their cohort roster, while `EnrollmentService` enforces course ownership.
- **Atomic Enrollment & Re-enrollment:** `EnrollmentService.enroll` runs in a single `@Transactional` method checking Rule 1 (`COHORT_NOT_OPEN`), Rule 2 (`ALREADY_ENROLLED`), Rule 3 (`PREREQUISITE_NOT_MET`), and Rule 4 (`COHORT_FULL`) in exact order. A `WITHDRAWN` enrollment is reactivated on re-enrollment to respect `uq_enrollments_student_cohort`, and `DataIntegrityViolationException` is translated to `409 ALREADY_ENROLLED`.
- **Observer Pattern:** `EnrollmentService` publishes `EnrollmentConfirmed` via `ApplicationEventPublisher`; `EnrollmentConfirmedListener` logs a welcome message via `@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)`.
- **My Enrollments Progress:** `MyEnrollmentResponse.progressPercentage` returns `0` as a temporary placeholder until Phase 7 (Lesson Progress) is implemented.

---

## 6. Phase 7 — Lesson Progress

- **No schema changes.** Uses existing `lesson_progress` table with `uq_progress_enrollment_lesson` (`UNIQUE (enrollment_id, lesson_id)`). `ddl-auto=validate` unchanged.
- **Idempotency & Concurrency:** `LessonProgressService.completeLesson` checks `findByEnrollmentIdAndLessonId` first, then saves via `saveAndFlush` outside a rollback-marked outer transaction; any concurrent `DataIntegrityViolationException` from `uq_progress_enrollment_lesson` is caught and resolved by fetching the committed row, returning HTTP `200 OK` with the single record.
- **My Enrollments Progress (N+1-Free):** `EnrollmentService.getMyEnrollments` replaces the `0` placeholder using two grouped count queries (`LessonProgressRepository.countCompletedByEnrollmentIds` and `LessonRepository.countByCourseIds`) and `Math.round((completed * 100.0) / total)` (returning `0` when a course has 0 lessons).

---

## 7. Pre-Phase 8 Alignment

- **Dockerfiles:** Updated `lms-service/Dockerfile` and `notification-service/Dockerfile` runtime stages to run as non-root user `app` (`addgroup -S app && adduser -S app -G app`, `USER app`).
- **GitHub Actions CI:** Updated `.github/workflows/ci.yml` to build both `route-lms-service:ci` and `route-notification-service:ci` Docker images in addition to `mvn clean test -B`.
- **Documentation & Postman:** Reconciled `PROJECT_REQUIREMENTS.md`, updated `README.md`, added `docs/internal/PRE_PHASE_8_AUDIT.md`, `docs/internal/PRE_PHASE_8_COMPLETION_REPORT.md`, and `docs/internal/PHASE_8_READINESS.md`, and created a 7-folder Postman collection + environment under `postman/`.
- **AOP Cross-Cutting Logging:** Implemented `SlowServiceMethodAspect` (`> 500 ms` threshold) with unit tests (`SlowServiceMethodAspectTest`).

---

## 8. Phase 8.1 — GradeCalculator (TDD)

- **Purpose & Formula:** Implemented `GradeCalculator` (`lms-service/src/main/java/com/route/lms/submission/service/GradeCalculator.java`) as a pure Java 21 domain calculation class with zero Spring, JPA, HTTP, or database dependencies. Calculates `(sum(student finalScores) / sum(all cohort assignment maxScores)) * 100` using `BigDecimal` and Java Streams, dividing directly to scale `2` with `RoundingMode.HALF_UP` (`totalFinalScore.multiply(ONE_HUNDRED).divide(totalMaxScore, 2, RoundingMode.HALF_UP)`).
- **Input Validation Contract:**
  - `studentId == null` → throws `IllegalArgumentException`.
  - `cohortAssignments == null` → throws `IllegalArgumentException`.
  - `submissions == null` → throws `IllegalArgumentException`.
  - Empty `cohortAssignments` → safely returns `BigDecimal("0.00")` (scale `2`) without division by zero.
  - Empty `submissions` → valid; all cohort assignments contribute `0` to the numerator while keeping their `maxScore` in the denominator.
- **Missing & Unreviewed Submissions:** Assignments without a submission for the target student — as well as unreviewed/ungraded submissions (`status != SubmissionStatus.GRADED` or `finalScore == null`) — contribute `0` to the numerator while their assignment's `maxScore` remains in the denominator. Late submissions use `finalScore` (post-penalty), never raw `score`.
- **Database Initialization Cleanup:** Removed the duplicate scratch script `database/init/Admin.sql` (`6ba8f0b`) and added it to `.gitignore` so Oracle container initialization executes only the canonical scripts `01-create-users.sql` through `04-report-view.sql`.
- **TDD Git History (Branch `feature/phase-8.1-grade-calculator`):**
  1. Initial failing tests (`8a2b6b3`): `test(phase-8.1): add failing GradeCalculator tests`.
  2. Initial implementation (`6009e3a`): `feat(phase-8.1): implement BigDecimal GradeCalculator`.
  3. Null-contract failing tests (`2b27438`): `test(phase-8.1): validate null GradeCalculator inputs`.
  4. Null-contract fix (`0afd0cd`): `fix(phase-8.1): enforce GradeCalculator input contract`.
- **Verification:** `GradeCalculatorTest` (17/17 passing), full `lms-service` regression suite (139/139 passing), and `notification-service` regression suite (3/3 passing). Phases 8.2–8.4 remain intentionally unimplemented.

---

## 9. Phase 8.2 — Assignment Management

- **Endpoint:** Implemented `POST /api/v1/cohorts/{id}/assignments` in `AssignmentController` (`lms-service/src/main/java/com/route/lms/assignment/controller/AssignmentController.java`), returning HTTP `201 Created` wrapped in `ApiResponse<AssignmentResponse>`.
- **DTOs & Validation:**
  - `CreateAssignmentRequest` (Java record): `title` (`@NotBlank`, `@Size(max = 200)` matching `assignments.title VARCHAR2(200)`), `description` (`@NotBlank`), `maxScore` (`Long`, `@NotNull`, `@Min(1)`, `@Max(9_999_999_999L)` matching Oracle `NUMBER(10)` positive range `1..9,999,999,999`, also enforced in `AssignmentService`), `dueAt` (`@NotNull`, `LocalDateTime` — no artificial `@Future` restriction), `latePolicy` (`@NotNull`, `LatePolicy`), and `penaltyPercent` (`@Min(0)`, `@Max(50)` + `@AssertTrue` conditional rule: required `0..50` for `FIXED_PENALTY`, must be `null` for `REJECT_LATE`).
  - `AssignmentResponse` (Java record): exposes `id`, `cohortId`, `title`, `description`, `maxScore`, `dueAt`, `latePolicy`, `penaltyPercent` (never exposes JPA entities or lazy `submissions`).
  - Added `@ExceptionHandler(HttpMessageNotReadableException.class)` in `GlobalExceptionHandler` so malformed JSON or invalid enum values (e.g., invalid `latePolicy`) return HTTP `400 VALIDATION_ERROR` instead of `500`.
- **Ownership & Authorization:** Controller enforces `@PreAuthorize("hasRole('INSTRUCTOR')")` (explicitly excluding `STUDENT` and `ADMIN`). `AssignmentService.createAssignment` loads the cohort in a single query via `CohortRepository.findByIdWithCourseAndInstructor(cohortId)` (`404 COHORT_NOT_FOUND` if missing), verifies `Role.INSTRUCTOR`, and verifies the authenticated user's ID matches `cohort.getCourse().getInstructor().getId()` (`403 FORBIDDEN` via `AccessDeniedException` otherwise).
- **Persistence & Schema:** Uses existing `Assignment` entity, `AssignmentRepository`, and `assignments` table with `ddl-auto=validate` unchanged. `GradeCalculator` and `GradeCalculatorTest` remain completely untouched.
- **Test Coverage:** `AssignmentServiceTest` (11 unit tests) and `AssignmentControllerTest` (14 MockMvc security/validation tests). Full regression verified on H2 (`test` profile): `lms-service` 164/164, `notification-service` 3/3. Phases 8.3 and 8.4 remain NOT STARTED.

---

## 10. Phase 8.3 — Submission Management & Strategy/Factory Patterns

- **Endpoints:**
  - `POST /api/v1/assignments/{id}/submissions` (`@PreAuthorize("hasRole('STUDENT')")`) → HTTP `201 Created` (`ApiResponse<SubmissionResponse>`).
  - `GET /api/v1/submissions/{id}` (`@PreAuthorize("isAuthenticated()")`) → HTTP `200 OK` (`ApiResponse<SubmissionResponse>`) for author student, owning course instructor, or `ADMIN`; **HTTP `404 SUBMISSION_NOT_FOUND`** for all other authenticated users (existence-hiding).
- **Strategy Pattern (`com.route.lms.submission.policy`):**
  - `LatePolicyStrategy`: evaluates whether a submission at `submittedAt` is permitted and returns `late` (`submittedAt.isAfter(assignment.getDueAt())`; boundary `submittedAt.equals(dueAt)` is on-time).
  - `RejectLateStrategy` (`@Component("rejectLate")`): throws `BusinessRuleException("DEADLINE_PASSED", ...)` (`422`) when late; returns `false` when on-time.
  - `FixedPenaltyStrategy` (`@Component("fixedPenalty")`): accepts late submissions and returns `true` (`late = true`) without applying grading penalty (deferred to Phase 8.4).
- **Factory Pattern (`LatePolicyStrategyFactory`):**
  - Injects both Spring beans via `@Qualifier("rejectLate")` and `@Qualifier("fixedPenalty")` to disambiguate multiple `LatePolicyStrategy` implementations and centralize policy selection.
  - `SubmissionService` delegates directly via `latePolicyStrategyFactory.getStrategy(assignment.getLatePolicy())` with zero `if`/`switch` branching on `LatePolicy`.
- **Duplicate Prevention & Concurrency:** Checked at application level (`SubmissionRepository.existsByAssignmentIdAndStudentId`) AND enforced at database level by `uq_submissions_assign_student` (`UNIQUE (assignment_id, student_id)`), with `DataIntegrityViolationException` on `saveAndFlush` translated to HTTP `409 DUPLICATE_SUBMISSION`.
- **Test Coverage:** `RejectLateStrategyTest` (3), `FixedPenaltyStrategyTest` (3), `LatePolicyStrategyFactoryTest` (3), `SubmissionServiceTest` (12), and `SubmissionControllerTest` (14) — 35 new tests. Full regression verified on H2 (`test` profile): `lms-service` 199/199, `notification-service` 3/3. `GradeCalculator` untouched; Phase 8.4 remains NOT STARTED.

---

## 11. Pre-Phase 8.4 Hardening Summary

- **Hardening Fixes (`chore/pre-phase-8.4-hardening`):**
  - Migrated `Assignment.maxScore`, `CreateAssignmentRequest.maxScore`, and `AssignmentResponse.maxScore` from `Integer` to `Long` (OpenAPI `format = "int64"`) and enforced `[1, 9_999_999_999L]` (Oracle `NUMBER(10)`) in both DTO (`@Min(1)`, `@Max(9_999_999_999L)`) and `AssignmentService`.
  - Widened `submissions.score` and `submissions.final_score` from `NUMBER(5,2)` to `NUMBER(12,2)` in `Submission.java` and `database/init/02-lms-schema.sql` (existing local Oracle DB migration: `ALTER TABLE lms.submissions MODIFY (score NUMBER(12,2), final_score NUMBER(12,2));`).
  - Preserved verbatim student submission content (removed `.trim()`, retained blank-content rejection) and tightened `SubmissionService.isDuplicateSubmissionConstraintViolation` so only `uq_submissions_assign_student` maps to `409 DUPLICATE_SUBMISSION`.
  - Added `assignmentId` and `submissionId` to `postman/Route-LMS.postman_environment.json`.
- **Latest Verified Counts & CI:** `GradeCalculatorTest` (18/18), `AssignmentServiceTest` (19/19), `AssignmentControllerTest` (24/24), `SubmissionServiceTest` (17/17), `SubmissionControllerTest` (14/14), `SubmissionPersistenceIntegrationTest` (2/2), full `lms-service` (225/225), and `notification-service` (3/3) on H2 `test` profile; GitHub Actions Run [`50858817741`](https://github.com/Mahmoud-Gamal11/Route-Final-Project-LMS/actions/runs/50858817741) (`8343efe48fece67de3f9b2d53b512cc6cd34e875`): `completed / success` (`build-lms-service` + `build-notification-service` + both Docker image builds). Live Oracle 26ai Free, live Redis, and local Docker Compose runtime remain unexecuted locally. **Phase 8.4 remains NOT STARTED.**

---

## 12. Phase 8.4 — Grading & Notification Integration

- **Grading Endpoint:** Implemented `PUT /api/v1/submissions/{id}/grade` in `SubmissionController` (`@PreAuthorize("hasRole('INSTRUCTOR')")`) with `GradeSubmissionRequest` (`@NotNull @DecimalMin("0.00") BigDecimal score`, optional `feedback`), returning HTTP `200 OK` (`ApiResponse<SubmissionResponse>`).
- **Ownership & Validation:** `SubmissionService.gradeSubmission` loads the submission via `SubmissionRepository.findByIdWithDetails(id)` (`404 SUBMISSION_NOT_FOUND`), verifies `Role.INSTRUCTOR` and course ownership (`403 FORBIDDEN`), validates `0 <= score <= BigDecimal.valueOf(assignment.getMaxScore())` (`422 SCORE_EXCEEDS_MAX`), allows re-grading already `GRADED` submissions, and delegates `finalScore` calculation to `LatePolicyStrategy.calculateFinalScore` (zero `if`/`switch` on `LatePolicy` in `SubmissionService`).
- **Event & Outbound Notification Client:** Publishes `SubmissionGraded` via `ApplicationEventPublisher`; `SubmissionGradedListener` (`@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)`, no `fallbackExecution`) dispatches asynchronously via `NotificationClient` (Java `HttpClient`, 5s timeout, virtual-thread executor, `Semaphore(5)`, `X-Internal-Key`, failure-isolated).
- **Notification Service Internal Endpoint:** Implemented `POST /internal/notifications` in `notification-service` (`InternalNotificationController`, protected by `InternalKeyFilter`) with sealed `InternalNotificationEvent` (`ENROLLMENT_CONFIRMED`, `SUBMISSION_GRADED`, `CERTIFICATE_ISSUED`) and Java pattern-matching `switch` in `NotificationService.createFromEvent`.
- **Verification:** `lms-service`: **248/248** tests (`mvn clean test -B` + `mvn package -B`); `notification-service`: **9/9** tests (`mvn clean test -B` + `mvn package -B`). `GradeCalculator.java` untouched. Phase 9 not started.

---

## Phase 9 — Cohort Closure, Certificate Generation, Public Verification & Leaderboard (Completed)

- **Atomic Cohort Closure (`POST /api/v1/admin/cohorts/{id}/close`):** `ADMIN` only. `CohortClosureService` runs inside a single `@Transactional` boundary, reuses the untouched `GradeCalculator`, transitions `ACTIVE` enrollments to `PASSED` (`>= 60.00`) or `FAILED` (`< 60.00`), leaves `WITHDRAWN` untouched, transitions `IN_PROGRESS` cohorts to `COMPLETED` (`409 COHORT_NOT_IN_PROGRESS` otherwise), and publishes `CertificateIssued` events.
- **Certificate Builder Pattern:** `Certificate` is now immutable after construction (no `@Setter`, `protected Certificate() {}` for JPA, strict `Certificate.builder()` validation). `VerificationCodeGenerator` generates 8-char `[A-Z0-9]` codes via `SecureRandom` with bounded uniqueness retry (max 10 attempts).
- **Public Verification (`GET /api/v1/certificates/verify/{code}`):** Public endpoint returning `studentName`, `courseTitle`, `finalGrade`, and `issuedAt` via N+1-free `@EntityGraph` query (`404 CERTIFICATE_NOT_FOUND` if unknown).
- **Java-Sorted Leaderboard (`GET /api/v1/cohorts/{id}/leaderboard`):** Accessible only to cohort students and the owning course instructor (`403` otherwise, `404` missing cohort). Top 10 students sorted strictly in Java with `Comparator` (`finalGrade` desc, `fullName` asc — zero SQL `ORDER BY`).
- **Notification Integration:** `CertificateIssuedListener` (`@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)`, no `fallbackExecution`) dispatches `CERTIFICATE_ISSUED` via `NotificationClient.sendCertificateIssuedAsync`, reusing the existing 5s `HttpClient`, virtual-thread executor, `Semaphore(5)`, and `X-Internal-Key` contract already handled by `notification-service`.
- **Verification:** `lms-service`: **273/273** tests (`mvn clean test -B` + `mvn package -DskipTests -B`); `notification-service`: **9/9** tests (`mvn clean test -B` + `mvn package -DskipTests -B`). `GradeCalculator.java` untouched. See `docs/internal/PHASE_9_IMPLEMENTATION_REPORT.md`.

---

## Phase 10 — Cohort Reports (Spring JDBC) (Completed)

- **Technology Decision:** Implemented using **Spring JDBC (`JdbcTemplate` + `RowMapper<CohortReportResponse>`)** per Task 9's explicit Spring JDBC requirement rather than a JPA `@Immutable` entity/repository. The existing Oracle view (`database/init/04-report-view.sql`) was preserved untouched.
- **Architecture (`com.route.lms.report`):** `ReportController` (`GET /api/v1/admin/reports/cohorts?minEnrollments=5`, `@PreAuthorize("hasRole('ADMIN')")`) → `ReportService` → `CohortReportDao` (`JdbcTemplate` + `RowMapper<CohortReportResponse>`) → `cohort_report_view`.
- **SQL Design:** Queries `cohort_report_view` with `GROUP BY` over all selected columns, `HAVING MAX(enrolled_count) >= ?` (positional JDBC `?` placeholder, zero SQL string concatenation), and `ORDER BY average_final_grade DESC NULLS LAST, cohort_id ASC` so unclosed cohorts with `NULL` average grades appear after graded cohorts.
- **Validation & Exception Hardening:** `minEnrollments` is required and constrained with `@Min(1)`. `GlobalExceptionHandler` was hardened with targeted `400 VALIDATION_ERROR` handlers for `MissingServletRequestParameterException`, `MethodArgumentTypeMismatchException`, `jakarta.validation.ConstraintViolationException`, and `HandlerMethodValidationException`.
- **H2 View Testing & Limitations:** `CohortReportDaoTest` and `CohortReportIntegrationTest` initialize `cohort_report_view` in H2 Oracle compatibility mode via `lms-service/src/test/resources/sql/cohort-report-view-h2.sql` and execute the real JDBC SQL query end-to-end. Live Oracle 26ai Free execution remains `NOT VERIFIED` in automated CI.
- **Verification:** `lms-service`: **290/290** tests (`mvn clean test -B` + `mvn package -DskipTests -B`); `notification-service`: **9/9** tests (`mvn clean test -B` + `mvn package -DskipTests -B`).

---

## Phase 11 — Final Integration, Runtime Verification & Delivery Readiness (Completed)

- **Mandatory Gap Fix (`EnrollmentConfirmed` Notification Dispatch):** Added `NotificationClient.sendEnrollmentConfirmedAsync(EnrollmentConfirmed)` and wired `EnrollmentConfirmedListener` (`@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)`, no `fallbackExecution`, failure-isolated) so all 3 mandatory notification events (`ENROLLMENT_CONFIRMED`, `SUBMISSION_GRADED`, `CERTIFICATE_ISSUED`) dispatch asynchronously after commit.
- **Full-Journey Integration Test:** Added `FullJourneyIntegrationTest` (`@SpringBootTest`, `@AutoConfigureMockMvc`, H2 `cohort_report_view`) verifying the complete end-to-end business workflow from `POST /api/v1/auth/register` through `GET /api/v1/admin/reports/cohorts?minEnrollments=1`, plus explicit proof that enrollment commits even when `NotificationClient` fails.
- **Runtime Verification:** Verified live Oracle 26ai Free (`23.26.3.0.0`, 11 LMS tables + `COHORT_REPORT_VIEW` + `NOTIFY.NOTIFICATIONS` + live Phase 10 JDBC SQL), live Redis 7 container (`PING`/`SET`/`TTL 600`/`DEL`), and `docker compose config` (exit 0).
- **Submission Artifacts:** Generated `docs/erd.png`, reconciled `PROJECT_REQUIREMENTS.md`, updated `README.md` with all 20 delivery items, and added `docs/internal/PHASE_11_REQUIREMENTS_AUDIT.md`, `docs/internal/PHASE_11_DATABASE_RUNTIME_REPORT.md`, `docs/internal/PHASE_11_REDIS_VERIFICATION.md`, and `docs/internal/PHASE_11_DOCKER_DEPLOYMENT_REPORT.md`.
- **Verification:** `lms-service`: **293/293** tests (`mvn clean test -B` + `mvn package -DskipTests -B`); `notification-service`: **9/9** tests (`mvn clean test -B` + `mvn package -DskipTests -B`).

---

## Phase 11 Corrective Pass — Official PDF Reporting Reconciliation & Full Live Runtime Verification (Completed)

- **Task 9 Correction (JDBC → `@Immutable` JPA per Nov 27, 2026 Official PDF p. 11):** Replaced the earlier Phase 10 `CohortReportDao` (`JdbcTemplate`) with read-only `@Immutable` `CohortReportView` (`@Table(name = "cohort_report_view")`, `@Id` on `cohortId`, `insertable=false, updatable=false`) and read-only Spring Data JPA `CohortReportRepository extends Repository<CohortReportView, Long>` with one `@Query` using `:minEnrollments` and portable `CASE WHEN r.averageFinalGrade IS NULL THEN 1 ELSE 0 END ASC, r.averageFinalGrade DESC, r.cohortId ASC`. Removed obsolete `CohortReportDao` and `CohortReportDaoTest`.
- **Oracle `ORA-22848` CLOB Fix (Discovered via Live Oracle 26ai Verification):** Removed SQL `DISTINCT` from `CourseRepository.findByIdWithInstructorAndTags` (Hibernate 6 deduplicates `JOIN FETCH` automatically) and replaced `query.distinct(true)` in `CourseService.buildPublishedSpecification` with an `EXISTS` subquery so Oracle never compares `courses.description` (`CLOB`).
- **Live Runtime Verification (Oracle 26ai + Redis 7 + LMS:8080 + Notification:8081):** Migrated local `LMS.SUBMISSIONS` `SCORE`/`FINAL_SCORE` to `NUMBER(12,2)`; verified both services boot with `ddl-auto=validate`; verified live Redis `courses::1` creation (`TTL=600`), cache hit, and eviction on `PUT /api/v1/courses/1`; verified live JPA report query against `LMS.COHORT_REPORT_VIEW`; verified live HTTP `POST /internal/notifications` (`401` without `X-Internal-Key`, `ENROLLMENT_CONFIRMED` persisted on student enrollment).
- **Verification:** `lms-service`: **292/292** tests (`mvn clean test -B` + `mvn package -DskipTests -B`); `notification-service`: **9/9** tests (`mvn clean test -B` + `mvn package -DskipTests -B`).

---

## Phase 12.2 — Last-Seat Protection (Bonus 5, +5 Points) (Completed)

- **Schema & Migration:** Added `version NUMBER(19) DEFAULT 0 NOT NULL` to `LMS.COHORTS` in `database/init/02-lms-schema.sql` and created `database/migrations/V3__cohort_optimistic_locking_version.sql` for existing Oracle databases (sole supported execution contract: `SYS AS SYSDBA` connected to `FREEPDB1`, verified via `OracleV3MigrationIT` on a throwaway Oracle 23ai Free container seeded with the pre-V3 schema). `NOTIFY` schema untouched.
- **Entity & Transaction Boundary:** Added `@Version @Column(name = "version", nullable = false) private Long version;` to `Cohort`. Split enrollment into `EnrollmentTransactionService.enrollOnce` (`@Transactional`, applying `entityManager.lock(cohort, LockModeType.OPTIMISTIC_FORCE_INCREMENT)` while preserving the exact 4-rule validation order and narrowing `DataIntegrityViolationException` → `ALREADY_ENROLLED` strictly to `uq_enrollments_student_cohort` with cause preserved) and outer non-transactional `EnrollmentService.enroll` performing at most **1 automatic retry** in a fresh transaction on `ObjectOptimisticLockingFailureException`/`OptimisticLockException` (never retrying business or integrity exceptions).
- **Concurrency & Event Safety Verification:** `LastSeatConcurrencyTestcontainersIT` ran 10 concurrent threads against real Oracle 23ai Free for 1 available seat → exact **1** success, **9** `409 COHORT_FULL`, **1** `ACTIVE` enrollment in Oracle, **0** duplicates, **0** unexpected errors, and **1** committed `EnrollmentConfirmed` notification.
- **Verification:** `lms-service`: **330/330** unit tests + **19/19** Testcontainers ITs; `notification-service`: **19/19** unit tests + **5/5** Testcontainers ITs; `verify-docker-compose` passed in GitHub Actions.
