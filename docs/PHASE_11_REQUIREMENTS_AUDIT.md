# Route LMS — Phase 11 Requirements & Repository Audit (Corrective Pass)

**Date:** 2026-12-28  
**Repository:** `https://github.com/Mahmoud-Gamal11/Route-Final-Project-LMS`  
**Verified Base Branch:** `main` @ `077d9d25b6b43845ed85c1c90da79e3010a06ab3`  
**Corrective Branch:** `feature/phase-11-corrective-pass` (branched from `feature/phase-11-final-integration` @ `9f894fcaa0806f10aea353bbb5968a4e9a0fe977`)  
**Authoritative Specification:** Official *Route LMS — Spring Boot Final Project* PDF (Nov 27, 2026, 17 pages)

---

## 1. Corrective Pass Summary

1. **Task 9 Reporting Reconciled to Official PDF (p. 11):** Replaced the earlier Phase 10 Spring JDBC `CohortReportDao` with read-only `@Immutable` JPA entity `CohortReportView` (`@Table(name = "cohort_report_view")`, `@Id` on `cohortId`) and read-only Spring Data JPA `CohortReportRepository` (`@Query` with named parameter `:minEnrollments` and portable `CASE WHEN r.averageFinalGrade IS NULL THEN 1 ELSE 0 END ASC, r.averageFinalGrade DESC, r.cohortId ASC`). Removed duplicate production JDBC DAO.
2. **Oracle `ORA-22848` CLOB Fix:** Discovered during live Oracle 26ai runtime testing and fixed in `CourseRepository.findByIdWithInstructorAndTags` (removed SQL `DISTINCT` over `CLOB`) and `CourseService.buildPublishedSpecification` (replaced `query.distinct(true)` with `EXISTS` subquery).
3. **Full Live Runtime Verification:** Verified live Oracle 26ai (`ddl-auto=validate` on both services, `SUBMISSIONS` migrated to `NUMBER(12,2)`, live JPA report query), live Redis 7 (`courses::1` miss → `TTL=600` → hit → eviction on update), and live HTTP `lms-service:8080` → `notification-service:8081` (`401` without `X-Internal-Key`, `ENROLLMENT_CONFIRMED` persisted to `NOTIFY.NOTIFICATIONS`).

---

## 2. Mandatory Requirements Traceability Matrix

| ID | Official Requirement | Status | Verification Evidence | Remaining Gap |
|---|---|---|---|---|
| **T1** | Two Maven services (`:8080`, `:8081`), `dev`/`prod`, Swagger JWT, `@PostConstruct` dev seeder | **VERIFIED** | Both services boot live on Oracle 26ai + Maven packages + CI | None |
| **T2** | Manual SQL schema (`ddl-auto=validate`), constraints, index, `cohort_report_view`, `docs/erd.png` | **VERIFIED** | Live Oracle 26ai `ddl-auto=validate` passed for both `LMS` (11 tables + view) & `NOTIFY` (`NOTIFICATIONS`); `SUBMISSIONS` migrated to `NUMBER(12,2)`; `docs/erd.png` generated | None |
| **T3** | Register, Login (60m JWT, uniform `401`, 5-fail/15m `429`), `/users/me`, Admin create instructor | **VERIFIED** | Unit, MockMvc, FullJourney, and live HTTP login/register verified | None |
| **T4** | Course CRUD, lessons, publish/archive, filter/paginate/sort, N+1 fix, Redis `courses` cache (10m TTL + evict) | **VERIFIED** | `CourseQueryAndCacheIntegrationTest` + **live Redis 7 + live Oracle 26ai** (`courses::1`, `TTL=600`, evicted on `PUT /api/v1/courses/1`, `ORA-22848` fixed) | None |
| **T5** | Open cohort, status transitions, 4-rule atomic enroll + `EnrollmentConfirmed`, withdraw, `/enrollments/me`, roster | **VERIFIED** | Unit, MockMvc, FullJourney, and **live enroll → HTTP notification** verified | None |
| **T6** | Idempotent lesson completion (`200 OK`) & rounded `progressPercentage` | **VERIFIED** | Unit, MockMvc, `LessonProgressIntegrationTest`, `FullJourneyIntegrationTest` | None |
| **T7** | Assignments, submissions (Strategy/Factory/`@Qualifier`), grading, `404` hiding, `GradeCalculator` (TDD) | **VERIFIED** | Unit (18 `GradeCalculatorTest`), MockMvc, `SubmissionGradingIntegrationTest`, `FullJourneyIntegrationTest` | None |
| **T8** | Atomic close cohort, Certificate Builder, `CertificateIssued`, public verify, Java `Comparator` leaderboard | **VERIFIED** | Unit, MockMvc, `CohortClosureAtomicityIntegrationTest` (commit + real rollback), `FullJourneyIntegrationTest` | None |
| **T9** | `GET /api/v1/admin/reports/cohorts?minEnrollments=5` (`ADMIN`), `@Immutable` `CohortReportView` + JPA `@Query` (`:minEnrollments`) + README SQL injection note | **VERIFIED** | `CohortReportRepositoryTest` (3), `ReportServiceTest` (2), `ReportControllerTest` (9), `CohortReportIntegrationTest` (2), `FullJourneyIntegrationTest`, and **live Oracle 26ai JPA query (`200 OK`)** | None |
| **T10** | `notification-service` (`:8081`, `X-Internal-Key`, sealed interface + 3 records + switch) + LMS async `HttpClient` (5s, virtual threads, max 5 concurrent, `AFTER_COMMIT`, failure isolation) | **VERIFIED** | `InternalNotificationControllerTest`, `NotificationClientTest` (7), `FullJourneyIntegrationTest`, and **live HTTP `lms-service:8080` → `notification-service:8081`** (`401` without key, `ENROLLMENT_CONFIRMED` persisted in Oracle `NOTIFY`) | None |
| **T11** | Stateless JWT, `@PreAuthorize`, ownership, CORS, CSRF, `@Valid`, `@EgyptianMobile`, `@RestControllerAdvice`, AOP >500ms | **VERIFIED** | All controller/security/exception tests passing | None |
| **T12** | Enrollment unit tests, `GradeCalculator` TDD, `@WebMvcTest`, `@SpringBootTest` full journey + notification failure test, `mvn test` | **VERIFIED** | **292/292** LMS + **9/9** Notification tests passing in Maven & CI | None |
| **T13** | Multi-stage non-root Dockerfiles, `docker-compose.yml`, GitHub Actions CI, cloud deployment + public Swagger URL | **PARTIALLY_IMPLEMENTED** | `docker compose config` exit 0; CI builds both non-root Docker images | Local full `docker compose up` skipped to preserve user's Windows Oracle service on port 1521; **cloud VM deployment + public Swagger URL require external cloud hosting credentials** |
| **B1–B7** | Optional Bonus Tasks (Gateway, Refresh Tokens, Auth Service, AI Assistant, `@Version`, MailHog, Testcontainers) | **NOT_APPLICABLE** | Excluded per mandatory scope | Optional |
