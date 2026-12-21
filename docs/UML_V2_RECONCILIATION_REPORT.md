# Route LMS — UML V2 Reconciliation & Architecture Alignment Report

**Date:** 2026-12-21  
**Repository:** https://github.com/Mahmoud-Gamal11/Route-Final-Project-LMS  
**Verified `main` Baseline:** `008e8e2fe2e05f623a8bc6a4ad255e48fd0e858c` (PR #5 merge commit; CI Run `#50861104776`: `success`)  
**Working Branch:** `chore/pre-phase-8.4-readiness` (continuing from `6a24d34096e0ec091b5b9cbfab1467c451ad342c`, `0` commits behind `origin/main`)  
**Scope:** Documentation-only architecture reconciliation before Phase 8.4. **Zero source code, SQL, Docker, or Postman changes were made, and zero Phase 8.4 code was implemented.**

---

## 1. Executive Summary

This report reconciles the **ROUTE_LMS_CLASS_DIAGRAM V2.0** architecture reference against the **official Route Academy Spring Boot Final Project Specification PDF (17 pages, Nov 27, 2026)** and the **verified `main` implementation (`008e8e2`)**.

Key conclusions:
- **Core architecture (`lms-service:8080`, `notification-service:8081`, isolated Oracle `LMS`/`NOTIFY` schemas, Redis, Spring Security JWT, Strategy/Factory/Observer patterns)** matches the official PDF.
- **Three UML V2 / Q12 numeric contradictions** (`Assignment.maxScore` as `Integer` with a proposed `999` cap; `Submission.score`/`finalScore` as `NUMBER(5,2)`) are resolved in favor of the **verified hardened implementation** (`Long` `1..9,999,999,999` + `NUMBER(12,2)`), which satisfies the official PDF (`maxScore > 0` with no 999 cap) without Oracle `ORA-01438` overflow.
- **No Phase 8.4 code exists on `main`**, all Phase 8.4 prerequisites are in place, and **no blocking architectural conflicts prevent starting Phase 8.4**.

---

## 2. Verified Git Baseline

- **`origin/main`:** `008e8e2fe2e05f623a8bc6a4ad255e48fd0e858c`
- **Working Branch:** `chore/pre-phase-8.4-readiness` (`6a24d34096e0ec091b5b9cbfab1467c451ad342c` before this commit; `1` commit ahead of `origin/main`, `0` behind)
- **Open PRs:** None (`0` open PRs on GitHub)
- **Working Tree:** Clean before editing; only documentation files modified.

---

## 3. Source-of-Truth Hierarchy

1. **Primary Requirements Authority:** Official *Route LMS — Spring Boot Final Project* PDF (Nov 27, 2026, 17 pages).
2. **Implementation Reality Authority:** Actual source code, tests, and SQL scripts in `main` (`008e8e2`).
3. **Architecture Reference:** *ROUTE_LMS_CLASS_DIAGRAM V2.0* (reconciled below against #1 and #2).

---

## 4. UML V2 vs. Official Assignment & Implementation Traceability Matrix

| Item / UML Section | PDF Page | Actual File / Script | Status | Blocks Phase 8.4? | Notes / Resolution |
|---|---|---|---|---|---|
| Two mandatory microservices (`lms-service:8080`, `notification-service:8081`) | pp. 1, 3, 6, 12 | `lms-service/`, `notification-service/`, `docker-compose.yml` | **MATCH** | No | Strictly 2 mandatory services; no cross-schema DB access |
| Java 21, Spring Boot 3.4+, Maven, `ojdbc11`, Redis | pp. 1–2 | `lms-service/pom.xml`, `notification-service/pom.xml` | **MATCH** | No | Java 21, Spring Boot 3.4.5, `ojdbc11`, `spring-boot-starter-data-redis` |
| Oracle Database 23ai Free vs local 26ai Free (`23.26.3.0.0`) | pp. 1, 14 | `docker-compose.yml` (`gvenzl/oracle-free:23-slim-faststart`) | **MATCH** | No | Product naming/release-family distinction only; zero SQL/JDBC conflict |
| `Assignment.maxScore` (`Integer` + Q12 `999` cap in UML vs `Long` `1..9,999,999,999`) | pp. 3, 5 | `Assignment.java`, `CreateAssignmentRequest.java`, `AssignmentResponse.java`, `AssignmentService.java`, `02-lms-schema.sql` | **CONFLICT** | No | Keep `Long` `1..9,999,999,999`; PDF p. 5 has no `999` cap. Update UML V2 & Q12 |
| `Submission.score` & `finalScore` (`NUMBER(5,2)` in UML/PDF vs `NUMBER(12,2)` in repo) | pp. 3, 6 | `Submission.java`, `database/init/02-lms-schema.sql`, `SubmissionPersistenceIntegrationTest.java` | **CONFLICT** | No | Keep `NUMBER(12,2)` (`precision=12, scale=2`) to safely represent full `NUMBER(10)` `maxScore` + 2 decimals without `ORA-01438` |
| `GradeCalculator` (Pure Java, `BigDecimal`, scale `2`, `HALF_UP`, Streams, TDD) | pp. 10–11, 13 | `GradeCalculator.java`, `GradeCalculatorTest.java` (18/18) | **MATCH** | No | Uses `BigDecimal.valueOf(long)` directly; zero Spring/DB deps |
| Strategy & Factory (`LatePolicyStrategy`, `RejectLateStrategy`, `FixedPenaltyStrategy`, `LatePolicyStrategyFactory`, `@Qualifier`) | p. 10 | `com.route.lms.submission.policy.*`, `SubmissionService.java` | **MATCH** | No | Zero `if`/`switch` on `LatePolicy` in `SubmissionService` |
| Submission retrieval existence-hiding (`GET /api/v1/submissions/{id}` → `404`) | p. 10 | `SubmissionController.java`, `SubmissionService.java` | **MATCH** | No | Returns `404 SUBMISSION_NOT_FOUND` to unauthorized viewers |
| `SubmissionService` verbatim content & strict `uq_submissions_assign_student` detection | pp. 6, 10 | `SubmissionService.java`, `SubmissionServiceTest.java` | **IMPLEMENTED_BUT_NOT_DOCUMENTED** | No | Hardening safeguards present in code; UML V2 does not show constraint-discrimination helper |
| `PUT /api/v1/submissions/{id}/grade` + `finalScore` penalty + `SubmissionGraded` event | pp. 10, 12 | *(Not yet created)* | **DOCUMENTED_BUT_NOT_IMPLEMENTED** | Target of Phase 8.4 | Planned for Phase 8.4 (`docs/PHASE_8_4_IMPLEMENTATION_PLAN.md`) |
| `notification-service` `POST /internal/notifications` (sealed interface + 3 records + pattern-matching `switch`) | p. 12 | `InternalKeyFilter.java`, `NotificationType.java` exist; controller endpoint pending | **DOCUMENTED_BUT_NOT_IMPLEMENTED** | Target of Phase 8.4 / Task 10 | Wire DTOs must stay separate from LMS domain events & `NotificationType` entity enum |
| `lms-service` outbound Java `HttpClient` (5s timeout, virtual threads, max 5 concurrent, failure-isolated) | pp. 3, 12 | `app.notification.*` config exists; HTTP client pending | **DOCUMENTED_BUT_NOT_IMPLEMENTED** | Target of Phase 8.4 / Task 10 | Use `@TransactionalEventListener(AFTER_COMMIT)` + `Semaphore(5)` + `Executors.newVirtualThreadPerTaskExecutor()` |
| `EnrollmentConfirmed` event + `AFTER_COMMIT` listener | pp. 9, 12 | `EnrollmentConfirmed.java`, `EnrollmentConfirmedListener.java` | **MATCH** | No | Currently logs welcome message; will dispatch to notification-service once Task 10 client is added |
| Cohort closing, Builder pattern for `Certificate`, `CertificateIssued`, leaderboard | p. 11 | `Certificate.java`, `CertificateRepository.java` only | **NOT_APPLICABLE_YET** | No | Task 8 (Phase 9) |
| `cohort_report_view` SQL view vs `@Immutable` `CohortReportView` entity & `CohortReportRepository` (`:minEnrollments`) | pp. 7, 11 | `database/init/04-report-view.sql` exists; JPA entity/repo pending | **NOT_APPLICABLE_YET** | No | SQL view done (Task 2); JPA entity/repo/endpoint belong to Task 9 (Reports) |
| API Gateway, `RefreshToken`, `auth-service`, `assistant-service`, `Submission.aiFeedbackDraft`, `Cohort.version`, Email/MailHog, Testcontainers | pp. 14–16 | Not implemented | **BONUS_ONLY** | No | Optional bonus tasks (Bonus 1–7, +45 pts); never mandatory |

---

## 5. Numeric & Oracle Compatibility Decisions

1. **`Assignment.maxScore` → `Long` (`NUMBER(10)`, range `1..9,999,999,999`):**
   - Official PDF p. 5 specifies `maxScore: integer, required, greater than 0` (no `999` upper bound); p. 3 maps `integer → NUMBER(10)`.
   - Java `Integer` caps at `2,147,483,647` and cannot represent full `NUMBER(10)`. `Long` with `@Min(1)` + `@Max(9_999_999_999L)` in `CreateAssignmentRequest` and `AssignmentService.MAX_ORACLE_NUMBER_10` matches Oracle `NUMBER(10)` exactly.
   - **Decision:** Keep `Long` (`1..9,999,999,999`); revise UML V2 & Q12 to remove the `Integer` / `999` proposal.
2. **`Submission.score` & `Submission.finalScore` → `BigDecimal` (`NUMBER(12,2)`, max `9,999,999,999.99`):**
   - Official PDF p. 6 specifies `decimal(5,2)` *and* `between 0 and the assignment's maxScore`, which conflicts for `maxScore >= 1000`.
   - `NUMBER(12,2)` (`precision = 12, scale = 2`) resolves this safely without truncating any valid `NUMBER(10)` assignment score or 2-decimal penalty score, and remains 100% compatible with `GradeCalculator` (`BigDecimal`, scale `2`, `RoundingMode.HALF_UP`).
   - `enrollments.final_grade` and `certificates.final_grade` remain `NUMBER(5,2)` (percentages `0.00..100.00`).
   - Existing pre-hardening local Oracle DBs require: `ALTER TABLE lms.submissions MODIFY (score NUMBER(12,2), final_score NUMBER(12,2));`.
3. **Oracle Target Version:**
   - PDF p. 1/14 targets Oracle Database 23ai Free (`gvenzl/oracle-free`, `ojdbc11`). Local dev uses Oracle AI Database 26ai Free (`23.26.3.0.0`), while Docker Compose uses `gvenzl/oracle-free:23-slim-faststart`. This is a release-family naming distinction only; no compatibility conflict exists.

---

## 6. Event & Notification Architecture Reconciliation (4-Way Boundary)

| Layer | Responsibility | Current State |
|---|---|---|
| **A. Existing Infrastructure** | `Notification` entity (`NOTIFY` schema, scalar `Long userId`), `NotificationType` enum, `InternalKeyFilter` (`X-Internal-Key` → `401`), user notification endpoints, `app.notification.*` config | **Implemented** |
| **B. Existing Domain Event** | `EnrollmentConfirmed` record + `EnrollmentConfirmedListener` (`@TransactionalEventListener(AFTER_COMMIT)`) | **Implemented** (logging welcome message) |
| **C. Phase 8.4 / Task 10 Work** | `SubmissionGraded` LMS domain event; `POST /internal/notifications` in `notification-service` with sealed wire-event interface (`ENROLLMENT_CONFIRMED`, `SUBMISSION_GRADED`, `CERTIFICATE_ISSUED`) + 3 records + pattern-matching `switch`; LMS Java `HttpClient` (5s timeout, virtual-thread executor, max 5 concurrent calls, failure-isolated) | **Pending (Phase 8.4 / Task 10)** |
| **D. Later Cohort-Closure Work** | `CertificateIssued` event + Builder pattern for `Certificate` | **Pending (Task 8 / Phase 9)** |

**Clean Separation Rule:** Keep **LMS application domain events** (`EnrollmentConfirmed`, `SubmissionGraded`, `CertificateIssued` in `lms-service`), **notification-service wire payloads** (sealed interface + 3 records over HTTP `/internal/notifications`), and **`NotificationType` persistence enum** (stored in `notify.notifications.type`) as three distinct types — never merge them.

---

## 7. Core vs. Bonus Classification (PDF pp. 14–16)

| Feature | Classification | PDF Reference |
|---|---|---|
| API Gateway (Spring Cloud Gateway) | `BONUS_ONLY` (Bonus 1, +5 pts) | p. 14 |
| `RefreshToken` entity & `/auth/refresh`, `/auth/logout` | `BONUS_ONLY` (Bonus 2, +5 pts) | p. 14 |
| `auth-service` (port 8083) | `BONUS_ONLY` (Bonus 3, +10 pts) | pp. 14–15 |
| `assistant-service` (port 8082) & `Submission.aiFeedbackDraft` | `BONUS_ONLY` (Bonus 4, +10 pts) | p. 15 |
| `Cohort.version` (`@Version` optimistic locking) | `BONUS_ONLY` (Bonus 5, +5 pts) | p. 15 |
| Email notifications (Spring Mail + MailHog) | `BONUS_ONLY` (Bonus 6, +5 pts) | p. 15 |
| Testcontainers (Oracle + Redis in CI) | `BONUS_ONLY` (Bonus 7, +5 pts) | pp. 15–16 |

---

## 8. Open Decisions & Phase 8.4 Readiness Decision

- **Open Decision for Phase 8.4 Implementation:** Confirm whether `PUT /api/v1/submissions/{id}/grade` should allow re-grading an already `GRADED` submission (updating `score`/`finalScore`/`feedback`) or reject re-grading with `409`. (Official PDF p. 10 does not prohibit re-grading.)
- **Phase 8.4 Readiness Decision:** **READY (WITH DOCUMENTED RUNTIME LIMITATIONS)** — All Phase 8.4 prerequisites (`GradeCalculator`, `Assignment`/`Submission` entities with `NUMBER(10)`/`NUMBER(12,2)`, `LatePolicyStrategy` + `LatePolicyStrategyFactory`, `SubmissionRepository.findByIdWithDetails`, `NotificationType.SUBMISSION_GRADED`, `InternalKeyFilter`, `app.notification.*`) are verified on `main` (`008e8e2`), and zero Phase 8.4 code exists prematurely.
