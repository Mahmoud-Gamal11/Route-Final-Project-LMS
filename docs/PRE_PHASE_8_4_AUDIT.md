# Pre-Phase 8.4 — Engineering Audit Report

**Audit Date:** 2026-12-21  
**Baseline Audited:** `main` @ `961a4b9c5c729944e315500841b76fa71a476edd` (Post-Phase 8.3 merge; CI Run #11 `#50848788192`: `success`)  
**Hardening Branch:** `chore/pre-phase-8.4-hardening`  
**Scope:** Audit and hardening of Phases 8.1–8.3, database schema compatibility, time/clock handling, security, notification-service readiness, Postman, and documentation. **No Phase 8.4 grading or `SubmissionGraded` code was implemented.**

---

## 1. Audited Components

| Area | Files Audited | Compliance |
|---|---|---|
| Phase 8.1 — `GradeCalculator` | `GradeCalculator.java`, `GradeCalculatorTest.java` | Compliant (untouched) |
| Phase 8.2 — Assignment Management | `Assignment.java`, `LatePolicy.java`, `AssignmentRepository.java`, `CreateAssignmentRequest.java`, `AssignmentResponse.java`, `AssignmentService.java`, `AssignmentController.java`, `AssignmentServiceTest.java`, `AssignmentControllerTest.java` | Compliant |
| Phase 8.3 — Submission Management | `Submission.java`, `SubmissionStatus.java`, `SubmissionRepository.java`, `CreateSubmissionRequest.java`, `SubmissionResponse.java`, `LatePolicyStrategy.java`, `RejectLateStrategy.java`, `FixedPenaltyStrategy.java`, `LatePolicyStrategyFactory.java`, `SubmissionService.java`, `SubmissionController.java`, `SubmissionServiceTest.java`, `SubmissionControllerTest.java` | 2 confirmed defects fixed |
| Database Schema & Mappings | `database/init/01`–`04`, `Assignment.java`, `Submission.java`, `application.yml`, `application-test.yml` | 1 confirmed precision defect fixed |
| Notification Service Readiness | `NotificationController.java`, `NotificationService.java`, `NotificationType.java`, `InternalKeyFilter.java`, `SecurityConfig.java`, `docker-compose.yml` | Ready for Phase 8.4 integration (expected Phase 8.4 gaps documented) |
| Postman & Documentation | `postman/Route-LMS.postman_collection.json`, `postman/Route-LMS.postman_environment.json`, `docs/IMPLEMENTATION_NOTES.md`, `docs/PHASE_8_READINESS.md` | 1 confirmed env-variable gap fixed |

---

## 2. Confirmed Defects (Fixed in `chore/pre-phase-8.4-hardening`)

| ID | Severity | Component | Confirmed Defect | Fix Applied |
|---|---|---|---|---|
| **DEF-1** | **CRITICAL** | `Submission.java` & `database/init/02-lms-schema.sql` | `assignments.max_score` is `NUMBER(10)` (`@Min(1)`, no 999 upper cap), while `submissions.score` and `submissions.final_score` were `NUMBER(5,2)` (`precision = 5, scale = 2`, max `999.99`). Grading any valid assignment with `maxScore >= 1000` would fail in Oracle with `ORA-01438`. | Widened `submissions.score` and `submissions.final_score` to `NUMBER(12,2)` / `@Column(precision = 12, scale = 2)` in both `02-lms-schema.sql` and `Submission.java`. Preserves `ddl-auto=validate` and backward compatibility. Existing Oracle DBs require non-destructive `ALTER TABLE lms.submissions MODIFY (score NUMBER(12,2), final_score NUMBER(12,2));`. Verified via `SubmissionPersistenceIntegrationTest`. |
| **DEF-2** | **HIGH** | `SubmissionService.java` | `submission.setContent(request.content().trim())` mutated student submission content, stripping leading/trailing whitespace that can be semantically meaningful in code, Markdown, YAML, or JSON. | Stored `request.content()` verbatim without `.trim()` while adding a service-level `isBlank()` guard (in addition to DTO `@NotBlank`) so null/whitespace-only content is still rejected. Verified via unit & JPA integration tests. |
| **DEF-3** | **HIGH** | `SubmissionService.java` | Blanket `catch (DataIntegrityViolationException ex)` translated *all* DB integrity failures (e.g., unrelated unique constraints, FK violations, `NOT NULL` errors, numeric overflow) into HTTP `409 DUPLICATE_SUBMISSION`. | Tightened `isDuplicateSubmissionConstraintViolation(DataIntegrityViolationException)` to require an explicit `uq_submissions_assign_student` constraint-name match via Hibernate `ConstraintViolationException.getConstraintName()` (immediately returning `false` for any other non-blank constraint name) or a nested `SQLException` with `ORA-00001`/SQLState `23505` whose message explicitly references `uq_submissions_assign_student`. Unrelated unique, bare `ORA-00001`, FK, `NOT NULL`, and numeric overflow violations propagate unmodified. *(Limitation: if a JDBC driver omits both constraint name and message text, the exception propagates rather than risking false-positive 409 classification.)* |
| **DEF-4** | **MEDIUM** | `postman/Route-LMS.postman_environment.json` | Missing `assignmentId` and `submissionId` environment variables referenced by folder `9. Submission Management`. | Added `assignmentId` and `submissionId` default entries to `Route-LMS.postman_environment.json`. |
| **DEF-5** | **HIGH** | `Assignment.java`, `CreateAssignmentRequest.java`, `AssignmentResponse.java`, `AssignmentService.java` | Oracle `assignments.max_score` is `NUMBER(10)` (`1..9,999,999,999`), whereas Java originally used `Integer` (max `2,147,483,647`), and `@Min(1)` alone allowed values `>= 10,000,000,000` that overflow Oracle `NUMBER(10)`. | Migrated `maxScore` from `Integer` to `Long` (OpenAPI `format = "int64"`, `minimum = "1"`, `maximum = "9999999999"`) across `Assignment`, `CreateAssignmentRequest`, `AssignmentResponse`, and all tests. Enforced `@Min(1)` + `@Max(9_999_999_999L)` in `CreateAssignmentRequest` and independent `[1, 9_999_999_999L]` range validation in `AssignmentService` before persistence. Verified `GradeCalculator` uses `BigDecimal.valueOf(long)` with zero `.intValue()` narrowing, and verified `1..9,999,999,999` acceptance + `10,000,000,000`/`0`/`-1`/`null` rejection across service, MockMvc, Jackson, and H2 Oracle-mode JPA persistence. |

### Hibernate 6.6 + Oracle `NUMBER(10)` Mapping Investigation
- **Finding:** In Hibernate 6.6.13 (`OracleDialect`), Java `Long` maps to `SqlTypes.BIGINT` (`NUMBER(19,0)`). In JPA, `@Column(precision, scale)` applies only to exact decimal types (`BigDecimal`/`BigInteger`) and is ignored for `Long`; therefore `@Column(name = "max_score", nullable = false)` is intentionally kept clean without misleading `precision`/`scale` attributes, while the `[1, 9_999_999_999L]` contract is enforced at both DTO (`@Min`/`@Max`) and Service (`AssignmentService.MAX_ORACLE_NUMBER_10`) boundaries before persistence.
- **Schema Validation (`ddl-auto=validate`):** Preserved unchanged. `assignments.max_score NUMBER(10) NOT NULL` remains untouched.
- **Live Oracle Verification Procedure (when running against local Oracle 26ai Free):**
  1. Apply non-destructive widening on existing local DB if initialized earlier: `ALTER TABLE lms.submissions MODIFY (score NUMBER(12,2), final_score NUMBER(12,2));`
  2. Verify column metadata: `SELECT column_name, data_type, data_precision, data_scale FROM user_tab_columns WHERE table_name IN ('ASSIGNMENTS','SUBMISSIONS') AND column_name IN ('MAX_SCORE','SCORE','FINAL_SCORE');`
  3. Start `lms-service` with `SPRING_PROFILES_ACTIVE=dev` (`ddl-auto=validate`) and verify startup succeeds cleanly.
  4. Create an assignment with `maxScore = 9999999999` via `POST /api/v1/cohorts/{id}/assignments` and confirm `201` with exact `9999999999`.

---

## 3. Potential Risks & Intentionally Unresolved Items

| Severity | Area | Finding & Why Not Changed Here |
|---|---|---|
| **MEDIUM** | Local Runtime Verification | Local `docker` CLI, live Oracle 26ai Free runtime test execution, and live Redis (`localhost:6379`) runtime execution were unavailable during automated Maven test runs (tests run on H2 Oracle-mode `test` profile, where H2 maps `Long` to `BIGINT` rather than enforcing Oracle's exact 10-digit `NUMBER(10)` width; Docker image builds run in GitHub Actions). |
| **LOW** | Entity `@PrePersist` Timestamps | `Submission.onCreate()` uses `LocalDateTime.now()` only as a fallback when `submittedAt == null`. `SubmissionService.submit()` always sets `submittedAt = LocalDateTime.now(clock)` explicitly using the injected UTC `Clock` bean, so business logic is deterministic. No change needed. |
| **LOW** | Earlier-Phase `LocalDateTime.now()` | Earlier phases (`CourseService`, `EnrollmentService`, `LessonProgressService`) use `LocalDateTime.now()` directly. Left untouched to avoid unrelated refactoring outside Phase 8 hardening scope. |
| **INFORMATIONAL** | Phase 8.4 Notification Integration | `notification-service` already defines `NotificationType.SUBMISSION_GRADED` and `InternalKeyFilter` (`X-Internal-Key` on `/internal/**`), and `lms-service` already defines `app.notification.base-url` and `app.notification.internal-api-key`. `POST /internal/notifications` and LMS `SubmissionGraded` publisher/listener remain intentionally unimplemented until Phase 8.4 / Notification integration. |
| **INFORMATIONAL** | Existing Local Oracle Schema Migration | If a developer already initialized a local Oracle PDB with the earlier `02-lms-schema.sql`, running `ALTER TABLE lms.submissions MODIFY (score NUMBER(12,2), final_score NUMBER(12,2));` aligns the existing table with `ddl-auto=validate`. |

---

## 4. Items Verified Clean (No Modification Needed)

- **`GradeCalculator` & `GradeCalculatorTest` (Phase 8.1):** Pure Java 21, `BigDecimal` direct scale `2` `HALF_UP`, strict null validation, 18/18 tests passing (`GradeCalculator.java` untouched; large `9_999_999_999L` regression test added in `GradeCalculatorTest`).
- **Strategy & Factory Patterns (Phase 8.3):** `LatePolicyStrategy`, `@Component("rejectLate") RejectLateStrategy`, `@Component("fixedPenalty") FixedPenaltyStrategy`, `@Qualifier`-injected `LatePolicyStrategyFactory`. Zero `if`/`switch` on `LatePolicy` in `SubmissionService`.
- **Security & Authorization (Phases 8.2–8.3):** `POST /api/v1/cohorts/{id}/assignments` restricted to owning course `INSTRUCTOR`; `POST /api/v1/assignments/{id}/submissions` restricted to `ACTIVE` enrolled `STUDENT`; `GET /api/v1/submissions/{id}` enforces existence-hiding `404 SUBMISSION_NOT_FOUND` for unauthorized viewers.
- **`enrollments.final_grade` & `certificates.final_grade`:** Percentage columns (`0.00`–`100.00`), so `NUMBER(5,2)` is sufficient and intentionally unchanged.

---

## 5. Final Readiness Decision

**READY WITH DOCUMENTED LIMITATIONS** — All confirmed Phase 8.1–8.3 defects are fixed and proven by automated unit and JPA integration tests; remaining limitations are local Oracle/Redis/Docker Compose runtime verification (Docker image builds verified in GitHub Actions).
