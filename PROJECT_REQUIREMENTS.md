# Route LMS — Project Requirements

**Authoritative Specification:** `Route LMS — Spring Boot Final Project` (November 27, 2026)  
**Repository:** https://github.com/Mahmoud-Gamal11/Route-Final-Project-LMS

---

## A. Project Overview

Route LMS is a REST-only Learning Management System backend for Route Academy built with Java 21 and Spring Boot.

- **Roles:** `STUDENT`, `INSTRUCTOR`, `ADMIN`.
- **Core Workflows:**
  - Admins publish/manage users (instructors), open and manage cohorts, close cohorts, and view cohort reports.
  - Instructors create/update/publish/archive courses, add lessons, create assignments, and grade submissions.
  - Students register, enroll in open cohorts (with prerequisite & seat checks), complete lessons, submit assignments, view grades/certificates, and read notifications.
  - Anyone can publicly verify an issued certificate by verification code.

---

## B. Technology Stack

- Java 21, Spring Boot 3.4.5, Maven
- Spring Web, Spring Validation (`@Valid`), Spring Data JPA / Hibernate (`ddl-auto=validate`)
- Oracle Database 23ai Free (Docker `gvenzl/oracle-free`) / Oracle AI Database 26ai Free (local dev), Oracle JDBC (`ojdbc11`)
- Spring Security, BCrypt, Stateless JWT (`jjwt 0.12.6`)
- Spring Cache with Redis (`spring-boot-starter-data-redis`)
- Spring AOP (`spring-boot-starter-aop`)
- Lombok, SLF4J, Springdoc OpenAPI / Swagger UI (`2.8.5`)
- JUnit 5, Mockito, MockMvc, H2 (test profile)
- Docker, Docker Compose, GitHub Actions

---

## C. Mandatory Two-Service Architecture

The project consists of **exactly two mandatory Spring Boot services**:

1. **`lms-service` (Port `8080`):** Owns schema `LMS`. Handles authentication/users, courses, lessons, tags, cohorts, enrollments, lesson progress, assignments, submissions, grading, certificates, leaderboard, and cohort reports.
2. **`notification-service` (Port `8081`):** Owns schema `NOTIFY`. Stores and serves user notifications (`ENROLLMENT_CONFIRMED`, `SUBMISSION_GRADED`, `CERTIFICATE_ISSUED`).

- **Database-per-service isolation:** Both schemas live in the same Oracle database container, with strictly isolated users and **no cross-schema queries or foreign keys**.
- **Service-to-service communication:** `lms-service` sends notification events asynchronously over HTTP (`POST /internal/notifications` with `X-Internal-Key`) after transaction commit. Failures in `notification-service` are logged as warnings and never fail the LMS transaction.
- **Note:** `assistant-service` is strictly an **optional bonus service (Bonus 4)** and does not replace `notification-service`.

---

## D. Database Requirements

- **LMS Schema (`database/init/02-lms-schema.sql`, `04-report-view.sql`):**
  - `users` (`User`) — unique `email`, `role` CHECK (`STUDENT`, `INSTRUCTOR`, `ADMIN`)
  - `tags` (`Tag`) — unique `name`
  - `courses` (`Course`) — unique `title`, `course_level` CHECK, `status` CHECK, FK to `users(id)`, optional self-FK `prerequisite_id`
  - `course_tags` — composite PK `(course_id, tag_id)`
  - `lessons` (`Lesson`) — `UNIQUE (course_id, order_index)`, CHECK `order_index >= 1`, `duration_minutes > 0`
  - `cohorts` (`Cohort`) — CHECK `end_date > start_date`, `capacity BETWEEN 1 AND 200`, `status` CHECK
  - `enrollments` (`Enrollment`) — `UNIQUE (student_id, cohort_id)`, index `idx_enrollments_cohort_status (cohort_id, status)`
  - `lesson_progress` (`LessonProgress`) — `UNIQUE (enrollment_id, lesson_id)`
  - `assignments` (`Assignment`) — CHECK `max_score > 0`, `late_policy` CHECK, `penalty_percent BETWEEN 0 AND 50`
  - `submissions` (`Submission`) — `UNIQUE (assignment_id, student_id)`, `is_late` `NUMBER(1)` with `NumericBooleanConverter`
  - `certificates` (`Certificate`) — `UNIQUE (enrollment_id)`, `UNIQUE (verification_code)`
  - `cohort_report_view` — joins `cohorts`, `courses`, `enrollments`
- **Notification Schema (`database/init/03-notification-schema.sql`):**
  - `notifications` (`Notification`) — `user_id` is a plain scalar `NUMBER(19)` (`Long`) with **no foreign key** to `lms.users`; `is_read` `NUMBER(1)` with `NumericBooleanConverter`; index `idx_notifications_user_read`.
- **Hibernate Validation:** `spring.jpa.hibernate.ddl-auto=validate` in both services.

---

## E. Mandatory Functional Requirements (Tasks 1–13)

1. **Setup (Task 1):** Two Maven services (`lms-service:8080`, `notification-service:8081`), `dev`/`prod` profiles, Swagger UI with JWT Bearer auth, `@PostConstruct` dev seeder (1 admin, 2 instructors, 5 students, 3 courses with 3+ lessons each, 1 open cohort).
2. **Database (Task 2):** Manual SQL schema, `ddl-auto=validate`, identity PKs, constraints, `enrollments(cohort_id, status)` index, `cohort_report_view`, `docs/erd.png`.
3. **Authentication & Users (Task 3):** Public `POST /api/v1/auth/register` (`STUDENT`, BCrypt, `@EgyptianMobile`), `POST /api/v1/auth/login` (60-min JWT, uniform 401 message, 5-attempt/15-min `ConcurrentHashMap` lockout -> `429`), `GET /api/v1/users/me`, Admin create instructor (`POST /api/v1/users/instructors`).
4. **Course Catalog (Task 4):** Create (`DRAFT`), update (not `ARCHIVED`), add lesson (unique `orderIndex`), publish (`DRAFT` with >=1 lesson), archive (`PUBLISHED`), list (`PUBLISHED` only, `q`, `level`, `tag`, pagination max 50, `sort=title|newest`), details (N+1 fixed + Redis cache `courses` 10-min TTL + `@CacheEvict`).
5. **Cohorts & Enrollment (Task 5):** Open cohort, status transitions (`OPEN->IN_PROGRESS|CANCELLED`, `IN_PROGRESS->CANCELLED`), 4-rule atomic enroll (`COHORT_NOT_OPEN`, `ALREADY_ENROLLED`, `PREREQUISITE_NOT_MET`, `COHORT_FULL`), `EnrollmentConfirmed` event, soft withdraw (`WITHDRAWN`), my enrollments, cohort roster.
6. **Lesson Progress (Task 6):** Idempotent lesson completion (`200 OK`) and rounded integer `progressPercentage` in `GET /api/v1/enrollments/me`.
7. **Assignments, Submissions & Grading (Task 7):** Instructor create assignment, student submit (unique per assignment, Strategy+Factory late policies), instructor grade (`finalScore`), view submission (`404` to unauthorized), `GradeCalculator` (TDD, `BigDecimal` scale 2 `HALF_UP`, Streams).
8. **Closing Cohort, Certificates & Leaderboard (Task 8):** Transactional cohort close (`>= 60` `PASSED` + Certificate Builder + `CertificateIssued`; `< 60` `FAILED`), public `GET /api/v1/certificates/verify/{code}`, Java `Comparator` top-10 leaderboard.
9. **Reports (Task 9):** `GET /api/v1/admin/reports/cohorts?minEnrollments=5` mapped via read-only `@Immutable` JPA entity (`CohortReportView`, `@Id` on `cohortId`) and Spring Data JPA `CohortReportRepository` with one `@Query` using named parameter `:minEnrollments` (corrected in Phase 11 corrective pass to match Nov 27, 2026 official PDF p. 11 verbatim).
10. **Notification Service (Task 10):** `POST /internal/notifications` (`X-Internal-Key`, sealed interface + 3 records + pattern-matching switch), user read endpoints, LMS async `HttpClient` (5s timeout, virtual threads, max 5 concurrent, `@TransactionalEventListener(AFTER_COMMIT)`).
11. **Security, Validation & Cross-Cutting (Task 11):** Stateless JWT, `@PreAuthorize`, service ownership checks, CORS from config, CSRF disabled, `@Valid` + `@EgyptianMobile`, single `@RestControllerAdvice` (`ErrorResponse`), AOP aspect logging service methods `> 500 ms`.
12. **Testing (Task 12):** Enrollment rules unit tests, `GradeCalculator` TDD tests, `@WebMvcTest` controller tests, `@SpringBootTest` full journey test.
13. **Docker, CI & Documentation (Task 13):** Multi-stage non-root Dockerfiles, `docker-compose.yml`, GitHub Actions CI (test + Docker build on `main`), `README.md`, Postman collection + environment.

---

## F. Design Patterns

| Pattern | Location | Responsibility |
| :--- | :--- | :--- |
| **Observer** | `EnrollmentConfirmed`, `SubmissionGraded`, `CertificateIssued` + `@TransactionalEventListener` listeners | Decouples domain services from logging and async notification dispatch |
| **Strategy** | `LatePolicyStrategy` (`RejectLatePolicy`, `FixedPenaltyPolicy`) | Encapsulates late-submission validation and `late` flag behavior per policy |
| **Factory** | `LatePolicyFactory` (with `@Qualifier` beans) | Resolves the `LatePolicyStrategy` implementation from `LatePolicy` enum without `if`/`switch` in `SubmissionService` |
| **Builder** | `Certificate` construction in cohort closing | Cleanly constructs `Certificate` instances with generated 8-char verification code and final grade |

---

## G. Optional Bonus Features (Out of Mandatory Scope)

1. **API Gateway:** Spring Cloud Gateway routing `/api/v1/notifications/**` and `/api/**`.
2. **Refresh Tokens:** `RefreshToken` entity, 15-min access token, `/auth/refresh`, `/auth/logout`.
3. **Auth Service:** Separate `auth-service` (port 8083).
4. **AI Assistant:** Separate `assistant-service` (port 8082) using Spring AI `ChatClient`.
5. **Last-Seat Protection:** `@Version` optimistic locking on `Cohort` with automatic retry.
6. **Email Notifications:** Spring Mail + MailHog in Docker Compose.
7. **Testcontainers:** `@SpringBootTest` against Oracle + Redis Testcontainers.

---

## H. Phase Completion Status

| Phase | Scope | Status | Notes |
| :--- | :--- | :--- | :--- |
| **Phases 1–3** | Foundation, Oracle schemas, Docker Compose, security & error base | **Completed** | Verified against local Oracle 23.26 |
| **Phase 4** | Authentication, JWT, Users, Lockout | **Completed** | Unit, MockMvc & live Oracle verified |
| **Phase 5** | Course Catalog, Lessons, Tags, N+1 fix, Redis Cache | **Completed** | Unit, integration & WebMvc verified; live Redis pending local Redis |
| **Phase 6** | Cohorts & Enrollment, Observer (`EnrollmentConfirmed`) | **Completed** | Unit & WebMvc verified |
| **Phase 7** | Lesson Progress & `progressPercentage` | **Completed** | Unit, WebMvc & concurrent integration verified |
| **Phase 8** | Assignments, Submissions, Strategy/Factory, Grading, `GradeCalculator` (TDD), Notification HTTP Integration | **Completed** | PRs #1–#7 merged; `GradeCalculator` TDD, Strategy/Factory, grading + `SubmissionGraded` AFTER_COMMIT |
| **Phase 9** | Close Cohort, Certificate Builder, Public Verification, Java-Sorted Leaderboard | **Completed** | PR #8 merged; atomic rollback verified; `CertificateIssued` AFTER_COMMIT |
| **Phase 10** | Cohort Reports (`GET /api/v1/admin/reports/cohorts?minEnrollments=5`) — initially Spring JDBC, corrected in Phase 11 to `@Immutable` JPA view per Nov 27, 2026 PDF | **Completed (Reconciled)** | PR #9 merged; refactored to `@Immutable` `CohortReportView` + `CohortReportRepository` (`:minEnrollments`) in Phase 11 corrective pass |
| **Phase 11** | Final Integration & Corrective Pass (`@Immutable` JPA reporting, `EnrollmentConfirmed` notification dispatch, Oracle `ORA-22848` CLOB fix, Full-Journey `@SpringBootTest`, Live Oracle + Redis + HTTP verification, ERD) | **Completed** | `feature/phase-11-corrective-pass`; **292** LMS + **9** Notification tests passing |
| **Phase 10** | Notification ingestion (`POST /internal/notifications`), LMS async sender, AOP `> 500ms` | **Partially Completed** | `NotificationController` (read/mark-read) & `InternalKeyFilter` exist; internal endpoint, async sender & AOP pending |
| **Phase 11** | Full-journey `@SpringBootTest`, ERD diagram, cloud deployment | **Not Started** | Pending completion of Phases 8–10 |
