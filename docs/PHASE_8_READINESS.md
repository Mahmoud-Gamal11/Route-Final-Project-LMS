# Phase 8 Readiness & Implementation Plan

**Target Phase:** Phase 8 — Assignments, Submissions & Grading  
**Prerequisite Baseline:** Phases 1–7 + Pre-Phase 8 + Phase 8.1 + Phase 8.2 verified (`lms-service`: 164 passing tests; `notification-service`: 3 passing tests)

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

- ~~Assignment request/response DTOs, `AssignmentService`, `AssignmentController`~~ (**COMPLETE — Phase 8.2**): `POST /api/v1/cohorts/{id}/assignments`, owning course `INSTRUCTOR` authorization, Bean Validation + conditional `penaltyPercent` validation, `AssignmentServiceTest` (11 tests), `AssignmentControllerTest` (14 tests), and Postman folder `8. Assignment Management`.
- Submission request/response DTOs, `SubmissionService`, `SubmissionController`:
  - `POST /api/v1/assignments/{id}/submissions` (active cohort enrollment, one submission per student/assignment -> `409`).
  - `PUT /api/v1/submissions/{id}/grade` (course instructor only, score `0..maxScore`, feedback, `finalScore`).
  - `GET /api/v1/submissions/{id}` (author student, course instructor, or `ADMIN`; **return `404` to anyone else** to hide existence).
- Late submission Strategy & Factory patterns:
  - `LatePolicyStrategy` interface
  - `RejectLatePolicy` (`@Component("rejectLatePolicy")` -> `422 DEADLINE_PASSED` when late)
  - `FixedPenaltyPolicy` (`@Component("fixedPenaltyPolicy")` -> accepts late submission with `late = true`)
  - `LatePolicyFactory` using `@Qualifier` injection (zero `if`/`switch` on policy inside `SubmissionService`)
- ~~`GradeCalculator`~~ (**COMPLETE — Phase 8.1**, commits `8a2b6b3`, `6009e3a`, `2b27438`, `0afd0cd`): pure Java 21 calculation class using `BigDecimal` (direct division to scale `2`, `RoundingMode.HALF_UP`) and Java Streams, enforcing strict null-input validation (`IllegalArgumentException`) and empty-cohort safety (`0.00`), with 17 TDD unit tests (`GradeCalculatorTest`).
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
2. **Commit 2 (Green — `6009e3a`) & Commit 4 (Green — `0afd0cd`):** Implemented `GradeCalculator` using `BigDecimal` (direct division to scale `2`, `RoundingMode.HALF_UP`) and Java Streams; verified all 17 unit tests and full regression suites (`lms-service`: 139/139, `notification-service`: 3/3).

### Phase 8.2 — Assignment Management — **COMPLETE**
- Created `CreateAssignmentRequest` (`title` max 200, `description`, `maxScore > 0`, `dueAt`, `latePolicy`, conditional `penaltyPercent` `0..50` for `FIXED_PENALTY` and `null` for `REJECT_LATE`) and `AssignmentResponse`.
- Implemented `AssignmentService` (using `CohortRepository.findByIdWithCourseAndInstructor`) + `AssignmentController` (`POST /api/v1/cohorts/{id}/assignments`), enforcing that only the **owning course's INSTRUCTOR** (not other instructors, `STUDENT`, or `ADMIN`) can create assignments.
- Added `HttpMessageNotReadableException` handling (`400 VALIDATION_ERROR`) in `GlobalExceptionHandler` and `8. Assignment Management` folder in `postman/Route-LMS.postman_collection.json`.
- Verified with `AssignmentServiceTest` (11/11), `AssignmentControllerTest` (14/14), and full regression suites (`lms-service`: 164/164, `notification-service`: 3/3).

### Phase 8.3 — Submission Management (Strategy + Factory) — **NOT STARTED**
- Implement `LatePolicyStrategy`, `RejectLatePolicy`, `FixedPenaltyPolicy`, and `LatePolicyFactory` with `@Qualifier`.
- Implement `SubmissionService.submit` enforcing active enrollment in the assignment's cohort, uniqueness (`409`), and delegating late handling to `LatePolicyFactory` with no `if`/`switch` on policy in `SubmissionService`.
- Implement `POST /api/v1/assignments/{id}/submissions`.
- Acceptance: `LatePolicyStrategyTest` + `SubmissionServiceTest` + `SubmissionControllerTest`.

### Phase 8.4 — Grading & Existence-Hiding Authorization — **NOT STARTED**
- Implement `PUT /api/v1/submissions/{id}/grade` (course instructor only; validates `0 <= score <= maxScore`; computes `finalScore = score * (100 - penaltyPercent) / 100` when late under `FIXED_PENALTY`; sets status `GRADED`; publishes `SubmissionGraded`).
- Implement `GET /api/v1/submissions/{id}` (author student, course instructor, or `ADMIN`; **all other authenticated users receive `404`**).
- Acceptance: Full unit, `@WebMvcTest`, and integration test pass, followed by `mvn clean test` on both services and push to `main`.

---

## 4. Dependencies, Risks & Scope Confirmation

- **Dependencies:** Relies on existing `Cohort`, `Enrollment`, `Assignment`, `Submission`, `LatePolicy`, `SubmissionStatus`, `User`, and `GlobalExceptionHandler`.
- **Key Risks:**
  - **TDD Git History:** The assignment explicitly requires committing failing `GradeCalculatorTest` tests *before* committing the `GradeCalculator` implementation.
  - **No `if`/`switch` on `LatePolicy` in `SubmissionService`:** Policy selection must be encapsulated in `LatePolicyFactory` with `@Qualifier` beans.
  - **Existence-Hiding (`404` vs `403`):** `GET /api/v1/submissions/{id}` must return `404` (not `403`) to unauthorized users so they cannot infer whether a submission exists.
- **Explicit Scope Confirmation:** **Phase 8.1 (`GradeCalculator` + `GradeCalculatorTest`) and Phase 8.2 (Assignment Management) are COMPLETE. Phases 8.3 and 8.4 (Submission controller/service/DTOs, LatePolicy strategies/factory, grading endpoint, `GET /api/v1/submissions/{id}`, and `SubmissionGraded` event) are NOT STARTED; full Phase 8 is not yet complete.**
