# Phase 8.4 — Grading & Integration Implementation Plan

**Target Phase:** Phase 8.4 — Grading, Final Score Penalty Calculation & `SubmissionGraded` Event  
**Authoritative Source:** Official Route LMS Spring Boot Final Project Specification (Nov 27, 2026)  
**Status:** **COMPLETE** *(Implemented on `feature/phase-8.4-grading-integration` — `lms-service`: 248/248 tests, `notification-service`: 9/9 tests)*

---

## 1. Official Requirements

- Implement instructor grading for student assignment submissions (`PUT /api/v1/submissions/{id}/grade`).
- Enforce course-owner `INSTRUCTOR` authorization.
- Validate raw score against `[0, assignment.maxScore]` using `BigDecimal`.
- Compute `finalScore` applying `FIXED_PENALTY` when `submission.late == true`, otherwise `finalScore = score`.
- Transition submission status to `SubmissionStatus.GRADED` and persist optional/required `feedback`.
- Publish a `SubmissionGraded` domain event after commit so notification delivery is decoupled from grading transaction success.

## 2. Endpoint Contract

- **Route:** `PUT /api/v1/submissions/{id}/grade`
- **Auth:** JWT Bearer token (`ROLE_INSTRUCTOR` + owning course instructor check).
- **Success:** HTTP `200 OK` returning `ApiResponse<SubmissionResponse>`.
- **Errors:**
  - `400 VALIDATION_ERROR`: missing/negative `score`, malformed JSON.
  - `401 UNAUTHORIZED`: missing/invalid JWT.
  - `403 FORBIDDEN`: `STUDENT`, `ADMIN`, or non-owning `INSTRUCTOR`.
  - `404 SUBMISSION_NOT_FOUND`: nonexistent submission.
  - `422 SCORE_EXCEEDS_MAX` (or `400` per project convention): `score > assignment.maxScore`.

## 3. Request & Response DTOs

- **`GradeSubmissionRequest` (`com.route.lms.submission.dto`):** Java record with `@NotNull @DecimalMin("0.00") BigDecimal score` and `String feedback`.
- **`SubmissionResponse` (Existing — Reuse As-Is):** Already exposes `id`, `assignmentId`, `assignmentTitle`, `studentId`, `studentName`, `content`, `submittedAt`, `late`, `score`, `finalScore`, `feedback`, `status`.

## 4. Authorization Requirements

- Controller: `@PreAuthorize("hasRole('INSTRUCTOR')")`.
- Service: Load submission via existing `SubmissionRepository.findByIdWithDetails(id)` (eagerly fetches `assignment.cohort.course.instructor`), verify `currentUser.getRole() == Role.INSTRUCTOR`, and verify `courseInstructor.getId().equals(currentUser.getId())` → throw `AccessDeniedException` (`403`) otherwise.

## 5. Validation Requirements

- `score` must be non-null, `>= 0`, and `<= BigDecimal.valueOf(assignment.getMaxScore())`.
- All arithmetic in `BigDecimal` (zero `double`/`float`, zero `.intValue()` narrowing).
- Compatible with `assignments.max_score NUMBER(10)` (`Long` up to `9,999,999,999`) and `submissions.score`/`final_score NUMBER(12,2)`.

## 6. Late Penalty Behavior

- If `Boolean.TRUE.equals(submission.getLate())` and `assignment.getLatePolicy() == LatePolicy.FIXED_PENALTY`:
  - `finalScore = score * (100 - penaltyPercent) / 100`, scaled to `2` with `RoundingMode.HALF_UP`.
  - Can be encapsulated via `LatePolicyStrategy` (e.g., `calculateFinalScore(BigDecimal rawScore, Assignment assignment)`) so `SubmissionService` continues to have **zero** `if`/`switch` on `LatePolicy`.
- If on-time (`late == false`): `finalScore = score.setScale(2, RoundingMode.HALF_UP)`.

## 7. Submission State Transition Requirements

- Initial state (from Phase 8.3): `status = SUBMITTED`, `score = null`, `finalScore = null`, `feedback = null`.
- Grading sets: `score`, `finalScore`, `feedback`, `status = SubmissionStatus.GRADED`.
- Document re-grading policy (updating an already `GRADED` submission vs rejecting — follow official PDF specification).

## 8. Transaction Requirements

- `SubmissionService.gradeSubmission(...)` annotated `@Transactional`.
- Publishes `SubmissionGraded` event via `ApplicationEventPublisher` inside the transaction.
- Event listener uses `@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)` so notifications fire only after DB commit and never roll back grading on HTTP failure.

## 9. Notification Integration Expectations (PDF p. 12)

- `notification-service` already has `NotificationType.SUBMISSION_GRADED` and `InternalKeyFilter` (`X-Internal-Key` on `/internal/**`).
- Per official PDF p. 12, `POST /internal/notifications` in `notification-service` models the three wire events (`ENROLLMENT_CONFIRMED`, `SUBMISSION_GRADED`, `CERTIFICATE_ISSUED`) as a **sealed interface with three records** and builds each notification's title/message via a **pattern-matching `switch`**.
- In `lms-service`, outbound notification dispatch uses Java's `HttpClient` with a **5-second timeout**, running asynchronously on a **virtual-thread executor** capped at **at most 5 concurrent calls** (`Semaphore(5)`), triggered via `@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)`, with `try/catch` warning logging so grading transactions never fail when `notification-service` is down.
- Keep LMS domain events (`SubmissionGraded`), HTTP wire payloads, and `NotificationType` persistence enum cleanly separated.

## 10–12. Required Tests

- **Unit Tests:** Penalty calculation (on-time, `FIXED_PENALTY` 0%/10%/50%, rounding `HALF_UP`, large `9,999,999,999` score), `SubmissionService.gradeSubmission` (owner instructor success, non-owner `403`, `STUDENT`/`ADMIN` `403`, missing submission `404`, `score < 0` / `score > maxScore`, `SubmissionGraded` event published).
- **Controller Tests (`SubmissionControllerTest`):** `200 OK` for owning instructor, `401` unauthenticated, `403` `STUDENT`/`ADMIN`/non-owner, `400` invalid score, `404` missing submission.
- **Integration Tests:** End-to-end persist & reload graded submission (`score`, `finalScore`, `GRADED`) + `GradeCalculator` integration verification.

## 13. TDD Execution Sequence

1. Write failing penalty calculation & `SubmissionService.gradeSubmission` tests → commit (RED).
2. Implement `GradeSubmissionRequest`, penalty calculation, `SubmissionGraded` event, and `SubmissionService.gradeSubmission` → commit (GREEN).
3. Write `SubmissionControllerTest` grading cases & implement `PUT /api/v1/submissions/{id}/grade` → commit.
4. Implement `SubmissionGraded` listener + `notification-service` internal endpoint (if in Phase 8.4 scope) with tests → commit.
5. Update Postman & docs, run full `mvn clean test -B` on both services, push & verify CI.

## 14. Expected Package/Class Responsibilities

- `com.route.lms.submission.dto.GradeSubmissionRequest`
- `com.route.lms.submission.event.SubmissionGraded`
- `com.route.lms.submission.event.SubmissionGradedListener`
- `com.route.lms.submission.service.SubmissionService` (extend with `gradeSubmission`)
- `com.route.lms.submission.controller.SubmissionController` (extend with `PUT /submissions/{id}/grade`)
- `com.route.lms.submission.policy.LatePolicyStrategy` / implementations (penalty calculation without `if`/`switch` in service)

## 15. Phase 8.4 Prerequisite Table & Acceptance Criteria

| Phase 8.4 Prerequisite | Existing Support | Missing Work | Risk |
|---|---|---|---|
| Course ownership resolution | `SubmissionRepository.findByIdWithDetails` (`@EntityGraph` loads `course.instructor`) | Grading ownership check in `SubmissionService.gradeSubmission` | Low |
| Score precision (`NUMBER(12,2)`) | `Submission.score` & `finalScore` widened to `NUMBER(12,2)` | Grading persistence & boundary tests | Low |
| Late penalty strategy | `LatePolicyStrategy` + `LatePolicyStrategyFactory` (`@Qualifier`) | Penalty calculation method + tests | Low |
| `GradeCalculator` | Pure Java `BigDecimal` calculator (18/18 tests) | Preserve untouched | Low |
| Notification delivery | `NotificationType.SUBMISSION_GRADED`, `InternalKeyFilter`, `app.notification.*` | `POST /internal/notifications`, `SubmissionGraded` event + isolated listener | Medium (service availability isolation) |

**Acceptance Criteria:** All new unit/controller/integration tests pass, `GradeCalculator` remains untouched, `mvn clean test -B` + `mvn package` pass for both services, and GitHub Actions CI passes on exact pushed SHA.
