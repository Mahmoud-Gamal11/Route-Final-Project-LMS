# Phase 8.4 Readiness Checklist

**Baseline:** `main` @ `961a4b9c5c729944e315500841b76fa71a476edd`  
**Hardening Branch:** `chore/pre-phase-8.4-hardening`  
**Final Decision:** **READY WITH DOCUMENTED LIMITATIONS**

| Requirement | Status | Evidence | Notes |
|---|---|---|---|
| Main baseline verified | **PASS** | `main` & `origin/main` @ `961a4b9c5c729944e315500841b76fa71a476edd`; Run #11 `#50848788192` `success` | Clean fast-forward sync before branching |
| Phase 8.1 stable | **PASS** | `GradeCalculatorTest`: 18/18 passing (incl. `9_999_999_999L` regression test) | `GradeCalculator.java` untouched; uses `BigDecimal.valueOf(long)` with zero narrowing |
| Phase 8.2 stable | **PASS** | `AssignmentServiceTest` (19/19) + `AssignmentControllerTest` (24/24) passing | `maxScore` migrated to `Long` with `[1, 9_999_999_999L]` enforced in DTO (`@Min`/`@Max`) and Service; `10,000,000,000` rejected with `400` / `IllegalArgumentException` |
| Phase 8.3 stable | **PASS** | Strategy/Factory (9/9) + `SubmissionServiceTest` (17/17) + `SubmissionControllerTest` (14/14) + `SubmissionPersistenceIntegrationTest` (2/2) | All Phase 8.3 hardening fixes verified |
| Submission content preserved | **PASS** | Removed `.trim()` in `SubmissionService`; verified by unit & JPA integration tests | Leading/trailing whitespace & multi-line preserved; whitespace-only rejected |
| Duplicate handling correct | **PASS** | Tightened `isDuplicateSubmissionConstraintViolation` in `SubmissionService` + unit/JPA tests | Only `uq_submissions_assign_student` -> `409 DUPLICATE_SUBMISSION`; unrelated unique, bare `ORA-00001`, FK, `NOT NULL`, and numeric overflow propagate unmodified |
| Score precision compatible | **PASS** | `Assignment.maxScore` migrated to `Long` (`NUMBER(10)`); `submissions.score` & `final_score` widened to `NUMBER(12,2)` | Supports full `1..9,999,999,999` + 2 decimals; `SubmissionPersistenceIntegrationTest` verifies `9999999999L` / `9999999999.00` / `8999999999.10` |
| Deadline handling deterministic | **PASS** | `SubmissionService` uses injected UTC `Clock` bean; exact `dueAt` equality tested for both policies | `submittedAt == dueAt` is on-time (`late=false`); `submittedAt > dueAt` is late |
| Oracle mappings reviewed | **PASS (Static + H2 Oracle Mode)** | `02-lms-schema.sql` matches JPA entities (`CLOB`, `TIMESTAMP`, `NumericBooleanConverter`, `NUMBER(12,2)`, `uq_submissions_assign_student`) | Live Oracle runtime validation not executed locally; existing local Oracle DBs should run `ALTER TABLE lms.submissions MODIFY (score NUMBER(12,2), final_score NUMBER(12,2));` |
| Authorization verified | **PASS** | `AssignmentControllerTest`, `SubmissionControllerTest`, `SubmissionServiceTest` | `401`/`403`/`404` existence-hiding rules verified; no `ADMIN` escalation |
| Strategy/Factory verified | **PASS** | `RejectLateStrategy` (`rejectLate`), `FixedPenaltyStrategy` (`fixedPenalty`), `LatePolicyStrategyFactory` (`@Qualifier`) | Zero `if`/`switch` on `LatePolicy` in `SubmissionService` |
| Notification architecture reviewed | **PASS** | `NotificationType.SUBMISSION_GRADED`, `InternalKeyFilter` (`X-Internal-Key`), `app.notification.*` properties verified | `POST /internal/notifications` & `SubmissionGraded` listener intentionally deferred to Phase 8.4 / Notification integration |
| Regression tests passed | **PASS** | `lms-service`: 225/225 (`mvn clean test -B`); `notification-service`: 3/3 (`mvn clean test -B`); both `mvn package -DskipTests -B` succeeded | Executed on Java 21 / Maven 3.9.16 (H2 `test` profile) |
| CI passed on exact SHA | **PASS** | Branch `chore/pre-phase-8.4-hardening` @ `8343efe48fece67de3f9b2d53b512cc6cd34e875` — Workflow Run [`50858817741`](https://github.com/Mahmoud-Gamal11/Route-Final-Project-LMS/actions/runs/50858817741): `completed / success` (`build-lms-service — success`, `build-notification-service — success`, both Docker image builds succeeded) | Verified on GitHub Actions Linux runners (distinct from local Docker Compose runtime) |
| Postman validated | **PASS** | `Route-LMS.postman_collection.json` (9 folders) & `Route-LMS.postman_environment.json` (10 vars incl. `assignmentId`, `submissionId`) validated via `ConvertFrom-Json` | No hardcoded credentials |
| Documentation aligned | **PASS** | `docs/PRE_PHASE_8_4_AUDIT.md`, `docs/PHASE_8_4_READINESS_CHECKLIST.md`, `docs/IMPLEMENTATION_NOTES.md`, `docs/PHASE_8_READINESS.md` | Phase 8.4 remains `NOT STARTED` |
