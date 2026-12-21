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
| **DEF-5** | **HIGH** | `Assignment.java`, `CreateAssignmentRequest.java`, `AssignmentResponse.java` | Oracle `assignments.max_score` is `NUMBER(10)` (`1..9,999,999,999`), whereas Java used `Integer` (max `2,147,483,647`), risking overflow/deserialization failure for valid `NUMBER(10)` values above `Integer.MAX_VALUE`. | Migrated `maxScore` from `Integer` to `Long` (OpenAPI `format = "int64"`) across `Assignment`, `CreateAssignmentRequest`, `AssignmentResponse`, and all test suites while preserving `@Min(1)` and `NUMBER(10)`. Verified `GradeCalculator` uses `BigDecimal.valueOf(long)` with zero `.intValue()` narrowing, and verified `9,999,999,999` through Bean Validation, Jackson JSON round-trip, `GradeCalculator`, and H2 Oracle-mode JPA persistence (`Assignment.maxScore = 9999999999L`, `Submission.score = 9999999999.00`, `finalScore = 8999999999.10`). |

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

- **`GradeCalculator` & `GradeCalculatorTest` (Phase 8.1):** Pure Java 21, `BigDecimal` direct scale `2` `HALF_UP`, strict null validation, 17/17 tests passing. Completely untouched.
- **Strategy & Factory Patterns (Phase 8.3):** `LatePolicyStrategy`, `@Component("rejectLate") RejectLateStrategy`, `@Component("fixedPenalty") FixedPenaltyStrategy`, `@Qualifier`-injected `LatePolicyStrategyFactory`. Zero `if`/`switch` on `LatePolicy` in `SubmissionService`.
- **Security & Authorization (Phases 8.2–8.3):** `POST /api/v1/cohorts/{id}/assignments` restricted to owning course `INSTRUCTOR`; `POST /api/v1/assignments/{id}/submissions` restricted to `ACTIVE` enrolled `STUDENT`; `GET /api/v1/submissions/{id}` enforces existence-hiding `404 SUBMISSION_NOT_FOUND` for unauthorized viewers.
- **`enrollments.final_grade` & `certificates.final_grade`:** Percentage columns (`0.00`–`100.00`), so `NUMBER(5,2)` is sufficient and intentionally unchanged.

---

## 5. Final Readiness Decision

**READY WITH DOCUMENTED LIMITATIONS** — All confirmed Phase 8.1–8.3 defects are fixed and proven by automated unit and JPA integration tests; remaining limitations are local Oracle/Redis/Docker Compose runtime verification (Docker image builds verified in GitHub Actions).
