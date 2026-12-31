# Phase 8 Readiness & Implementation Plan

**Target Phase:** Phase 8 — Assignments, Submissions & Grading  
**Prerequisite Baseline:** Phases 1–7 + Pre-Phase 8 + **Phase 8 (8.1–8.4 COMPLETE)** (`lms-service`: 248 passing tests; `notification-service`: 9 passing tests)

---

## 1. Existing Scaffolding (Verified — Preserve As-Is)

### Entities & Enums (`lms-service`)
- `com.route.lms.assignment.entity.Assignment` (`assignments` table: `id`, `cohort`, `title`, `description` `@Lob`, `maxScore`, `dueAt`, `latePolicy`, `penaltyPercent`, `submissions`)
- `com.route.lms.assignment.entity.LatePolicy` (`REJECT_LATE`, `FIXED_PENALTY`)
- `com.route.lms.submission.entity.Submission` (`submissions` table: `id`, `assignment`, `student`, `content` `@Lob`, `submittedAt`, `late` with `NumericBooleanConverter`, `score`, `finalScore`, `feedback` `@Lob`, `status`)
- `com.route.lms.submission.entity.SubmissionStatus` (`SUBMITTED`, `GRADED`)

### Repositories (`lms-service`)
- `com.route.lms.assignment.repository.AssignmentRepository` (`JpaRepository<Assignment, Long>`)
- `com.route.lms.submission.repository.SubmissionRepository` (`JpaRepository<Submission, Long>`)

### Database Schema (`database/init/02-lms-schema.sql`)
- `assignments` table with `fk_assignments_cohort`, `chk_assignments_max_score`, `chk_assignments_late_policy`, `chk_assignments_penalty` (`0..50`)
- `submissions` table with `fk_submissions_assignment`, `fk_submissions_student`, `uq_submissions_assign_student` (`UNIQUE (assignment_id, student_id)`), `chk_submissions_is_late`, `chk_submissions_status`

---

## 2. Still Missing (To Implement in Phase 8)

- ~~Assignment request/response DTOs, `AssignmentService`, `AssignmentController`~~ (**COMPLETE — Phase 8.2 + Hardening**): `POST /api/v1/cohorts/{id}/assignments`, owning course `INSTRUCTOR` authorization, Bean Validation + Oracle `NUMBER(10)` `[1, 9_999_999_999L]` `Long` `maxScore` + conditional `penaltyPercent` validation, `AssignmentServiceTest` (19 tests), `AssignmentControllerTest` (24 tests), and Postman folder `8. Assignment Management`.
- ~~Submission creation, retrieval, and Strategy/Factory patterns~~ (**COMPLETE — Phase 8.3**):
  - `POST /api/v1/assignments/{id}/submissions` (`ACTIVE` enrolled `STUDENT`, one submission per student/assignment -> `409 DUPLICATE_SUBMISSION`).
  - `GET /api/v1/submissions/{id}` (author student, owning course instructor, or `ADMIN`; **returns `404 SUBMISSION_NOT_FOUND` to anyone else** to hide existence).
  - `LatePolicyStrategy`, `RejectLateStrategy` (`@Component("rejectLate")`), `FixedPenaltyStrategy` (`@Component("fixedPenalty")`), and `LatePolicyStrategyFactory` (`@Qualifier` injection, zero `if`/`switch` on `LatePolicy` in `SubmissionService`).
- ~~Phase 8.4 Grading & Notification Integration~~ (**COMPLETE — Phase 8.4**):
  - `PUT /api/v1/submissions/{id}/grade` (owning course `INSTRUCTOR` only, `BigDecimal` score `0..maxScore`, `FIXED_PENALTY` finalScore via `LatePolicyStrategy`, re-grading allowed, `SubmissionGraded` event).
  - `SubmissionGradedListener` (`@TransactionalEventListener(AFTER_COMMIT)`) + `NotificationClient` (Java `HttpClient`, 5s timeout, virtual-thread executor, `Semaphore(5)`, failure-isolated).
  - `notification-service` `POST /internal/notifications` (protected by `X-Internal-Key`, sealed `InternalNotificationEvent` + 3 records + pattern-matching `switch`).
- ~~`GradeCalculator`~~ (**COMPLETE — Phase 8.1**, commits `8a2b6b3`, `6009e3a`, `2b27438`, `0afd0cd`): pure Java 21 calculation class using `BigDecimal` (direct division to scale `2`, `RoundingMode.HALF_UP`) and Java Streams, enforcing strict null-input validation (`IllegalArgumentException`) and empty-cohort safety (`0.00`), with 18 unit tests (`GradeCalculatorTest`, including `9_999_999_999L` regression coverage).
- `SubmissionGraded` application event published on grading.
- Unit, TDD, `@WebMvcTest`, and integration tests.

---

## 3. Phase 8 Subphase Execution Plan

### Phase 8.1 — GradeCalculator (TDD) — **COMPLETE**
1. **Commit 1 (Red — `8a2b6b3`) & Commit 3 (Red — `2b27438`):** Added `GradeCalculatorTest` (17 unit tests) covering:
   - All assignments graded with no penalty.
   - Missing submissions and empty `submissions` list counted as `0`.
   - Unreviewed (`SUBMITTED`) submissions counted as `0`.
   - Late submission with `FIXED_PENALTY` reflected in `finalScore` (not raw `score`).
   - Rounding edge cases (`BigDecimal`, direct division to scale `2`, `RoundingMode.HALF_UP`, exact `.xx5`).
   - Weighted assignments with different `maxScore` values, student filtering, decimal precision, and invalid domain inputs.
   - Strict null contract: null `studentId`, null `cohortAssignments`, and null `submissions` throw `IllegalArgumentException`; empty `cohortAssignments` returns `0.00` (scale `2`).
2. **Commit 2 (Green — `6009e3a`) & Commit 4 (Green — `0afd0cd`):** Implemented `GradeCalculator` using `BigDecimal` (direct division to scale `2`, `RoundingMode.HALF_UP`) and Java Streams; verified with 18/18 unit tests (`GradeCalculatorTest`) and full post-hardening regression suites (`lms-service`: 225/225, `notification-service`: 3/3).

### Phase 8.2 — Assignment Management — **COMPLETE**
- Created `CreateAssignmentRequest` (`title` max 200, `description`, `Long maxScore` `1..9_999_999_999`, `dueAt`, `latePolicy`, conditional `penaltyPercent` `0..50` for `FIXED_PENALTY` and `null` for `REJECT_LATE`) and `AssignmentResponse`.
- Implemented `AssignmentService` (using `CohortRepository.findByIdWithCourseAndInstructor`) + `AssignmentController` (`POST /api/v1/cohorts/{id}/assignments`), enforcing that only the **owning course's INSTRUCTOR** (not other instructors, `STUDENT`, or `ADMIN`) can create assignments.
- Added `HttpMessageNotReadableException` handling (`400 VALIDATION_ERROR`) in `GlobalExceptionHandler` and `8. Assignment Management` folder in `postman/Route-LMS.postman_collection.json`.
- Verified with `AssignmentServiceTest` (19/19), `AssignmentControllerTest` (24/24), and full regression suites (`lms-service`: 225/225, `notification-service`: 3/3).

### Phase 8.3 — Submission Management (Strategy + Factory) — **COMPLETE**
- Implemented `LatePolicyStrategy`, `RejectLateStrategy` (`@Component("rejectLate")`), `FixedPenaltyStrategy` (`@Component("fixedPenalty")`), and `LatePolicyStrategyFactory` (`@Qualifier` injection).
- Implemented `SubmissionService.submit` (`ACTIVE` cohort enrollment check, verbatim content preservation, `409 DUPLICATE_SUBMISSION` restricted to `uq_submissions_assign_student`, strategy delegation with zero `if`/`switch` on `LatePolicy`) and `SubmissionService.getSubmission` (existence-hiding `404` for unauthorized viewers).
- Implemented `POST /api/v1/assignments/{id}/submissions` and `GET /api/v1/submissions/{id}` in `SubmissionController`, plus Postman folder `9. Submission Management`.
- Verified with `RejectLateStrategyTest` (3), `FixedPenaltyStrategyTest` (3), `LatePolicyStrategyFactoryTest` (3), `SubmissionServiceTest` (17), `SubmissionControllerTest` (14), `SubmissionPersistenceIntegrationTest` (2), and full regression (`lms-service`: 225/225, `notification-service`: 3/3).

### Phase 8.4 — Grading & `SubmissionGraded` Event — **COMPLETE**
- Implemented `PUT /api/v1/submissions/{id}/grade` (`GradeSubmissionRequest`), strategy-based `finalScore` calculation (`LatePolicyStrategy.calculateFinalScore`), `SubmissionGraded` domain event, `SubmissionGradedListener` (`@TransactionalEventListener(AFTER_COMMIT)`), failure-isolated `NotificationClient` (Java `HttpClient` 5s timeout, virtual threads, `Semaphore(5)`), and `notification-service` `POST /internal/notifications` (sealed wire interface + pattern-matching `switch`).
- Verified with `lms-service`: **248/248** tests (`mvn clean test -B` + `mvn package -B`) and `notification-service`: **9/9** tests (`mvn clean test -B` + `mvn package -B`).

---

## 4. Dependencies, Risks & Scope Confirmation

- **Dependencies:** Relies on existing `Cohort`, `Enrollment`, `Assignment`, `Submission`, `LatePolicy`, `SubmissionStatus`, `User`, and `GlobalExceptionHandler`.
- **Key Risks:**
  - **TDD Git History:** The assignment explicitly requires committing failing `GradeCalculatorTest` tests *before* committing the `GradeCalculator` implementation.
  - **No `if`/`switch` on `LatePolicy` in `SubmissionService`:** Policy selection must be encapsulated in `LatePolicyFactory` with `@Qualifier` beans.
  - **Existence-Hiding (`404` vs `403`):** `GET /api/v1/submissions/{id}` must return `404` (not `403`) to unauthorized users so they cannot infer whether a submission exists.
- **Explicit Scope Confirmation:** **Phase 8 (8.1 `GradeCalculator`, 8.2 Assignment Management, 8.3 Submission Management + Strategy/Factory, and 8.4 Grading + Notification Integration) is COMPLETE. Phase 9 (Cohort Closure, Certificates & Leaderboard) has NOT started.**
