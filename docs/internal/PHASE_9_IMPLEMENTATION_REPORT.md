# Route LMS — Phase 9 Implementation Report
## Cohort Closure, Certificate Generation, Public Verification & Leaderboard

**Repository:** `Mahmoud-Gamal11/Route-Final-Project-LMS`  
**Feature Branch:** `feature/phase-9-cohort-closure-certificates`  
**Base Branch:** `main` (`31966fa228ebd644117ac77065b24ebe7332332c`)  
**Specification:** Route LMS — Spring Boot Final Project (Task 8, p. 11; Task 10, p. 12) & UML Class Diagram v2.0 (Diagram E, Sections 10.3, 10.4, 12, 12.2)

---

## 1. Executive Summary

Phase 9 implements all four mandatory deliverables in strict compliance with the official assignment specification and approved UML v2.0:

1. **Atomic Cohort Closure (`POST /api/v1/admin/cohorts/{id}/close`)** — `ADMIN`-only transactional operation that calculates final grades via the untouched `GradeCalculator`, transitions `ACTIVE` enrollments to `PASSED` (`>= 60.00`) or `FAILED` (`< 60.00`), leaves `WITHDRAWN` enrollments untouched, issues immutable certificates for passing students, transitions the cohort from `IN_PROGRESS` to `COMPLETED`, and publishes `CertificateIssued` events dispatched strictly `AFTER_COMMIT`.
2. **Certificate Generation (Builder Pattern)** — Refactored `Certificate` into an immutable JPA entity (`protected Certificate() {}`, no public setters) constructed exclusively via `Certificate.builder()` with strict domain invariant validation, paired with `VerificationCodeGenerator` (`SecureRandom`, `^[A-Z0-9]{8}$`) and bounded uniqueness retry (max 10 attempts) backed by Oracle `uq_certificates_code` and `uq_certificates_enrollment`.
3. **Public Certificate Verification (`GET /api/v1/certificates/verify/{code}`)** — Public (unauthenticated) endpoint returning `studentName`, `courseTitle`, `finalGrade`, and `issuedAt` via a single N+1-free `@EntityGraph` query, returning HTTP `404 CERTIFICATE_NOT_FOUND` for unknown codes.
4. **Java-Sorted Cohort Leaderboard (`GET /api/v1/cohorts/{id}/leaderboard`)** — Restricted exclusively to enrolled students of the cohort and the owning course instructor (`403` for all others, `404` for missing cohort), returning the top 10 graded students sorted **strictly in Java using `Comparator`** (`finalGrade` descending, `fullName` ascending — zero SQL `ORDER BY`).

---

## 2. Implemented Endpoints & Authorization Matrix

| Method | Endpoint | Authorization | Success | Error Codes |
|---|---|---|---|---|
| `POST` | `/api/v1/admin/cohorts/{id}/close` | `ADMIN` only | `200 OK` (`CohortClosureResponse`) | `401`, `403`, `404 COHORT_NOT_FOUND`, `409 COHORT_NOT_IN_PROGRESS` |
| `GET` | `/api/v1/certificates/verify/{code}` | **Public** (no JWT) | `200 OK` (`CertificateVerificationResponse`) | `404 CERTIFICATE_NOT_FOUND` |
| `GET` | `/api/v1/cohorts/{id}/leaderboard` | Cohort `STUDENT` or owning course `INSTRUCTOR` | `200 OK` (`List<LeaderboardEntryResponse>`, max 10) | `401`, `403 FORBIDDEN`, `404 COHORT_NOT_FOUND` |

---

## 3. Architectural & Design Pattern Compliance

- **Builder Pattern (`Certificate.Builder`):** `Certificate` removes `@Setter`, uses `protected Certificate() {}` for Hibernate proxy compatibility, and enforces all invariants in `Certificate.builder().build()`:
  - `enrollment != null` and `enrollment.getStatus() == EnrollmentStatus.PASSED`
  - `verificationCode` matches `^[A-Z0-9]{8}$`
  - `finalGrade != null` and `finalGrade >= 60.00` (scaled to 2 decimal places `HALF_UP`)
  - `issuedAt != null`
- **GradeCalculator Reuse:** `GradeCalculator.java` remains 100% untouched (pure Java 21, zero Spring/JPA dependencies). `CohortClosureService` instantiates `new GradeCalculator()` directly.
- **Atomicity & Rollback:** `CohortClosureService.closeCohort` executes inside a single `@Transactional` boundary using `saveAndFlush`. Verified by `CohortClosureAtomicityIntegrationTest`: an induced mid-closure failure rolls back all enrollment status/grade updates, persists 0 certificates, keeps the cohort `IN_PROGRESS`, and dispatches 0 notifications.
- **Observer Pattern + Failure-Isolated Notification Dispatch:**
  - `CertificateIssued` record published inside the closure transaction.
  - `CertificateIssuedListener` uses `@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)` without `fallbackExecution`, guaranteeing zero dispatches on rollback.
  - `NotificationClient.sendCertificateIssuedAsync(CertificateIssued)` reuses the existing 5-second `HttpClient`, virtual-thread executor, `Semaphore(5)` concurrency guard, and `X-Internal-Key` header.
  - `notification-service` already implements `CERTIFICATE_ISSUED` in `InternalNotificationEvent.CertificateIssuedPayload` and `NotificationService.createFromEvent` (verified in Phase 8.4; no duplication).
- **N+1 Prevention:**
  - `CertificateRepository.findByVerificationCodeWithDetails`: `@EntityGraph` fetches `enrollment`, `enrollment.student`, `enrollment.cohort`, `enrollment.cohort.course`.
  - `SubmissionRepository.findByCohortIdWithAssignmentAndStudent`: `@EntityGraph` fetches `assignment`, `student`.
  - `EnrollmentRepository.findByCohortIdAndStatusWithStudent` & `findByCohortIdWithFinalGradeAndStudent`: `@EntityGraph` fetches `student` with **no SQL `ORDER BY`**.
- **Database Schema:** No SQL changes required. Existing `database/init/02-lms-schema.sql` already defines `certificates` with `uq_certificates_enrollment` and `uq_certificates_code`. `spring.jpa.hibernate.ddl-auto=validate` preserved.

---

## 4. TDD Commit History

1. `test(phase-9): add cohort closure and certificate failing tests` — RED phase verified (`RED_EXIT=1`) + `docs/PHASE_9_PRE_IMPLEMENTATION_AUDIT.md`.
2. `feat(phase-9): implement atomic cohort closure, certificate builder, and leaderboard service` — GREEN core services & repositories (11/11 unit tests passing).
3. `feat(phase-9): add cohort closure, certificate verification, and leaderboard APIs` — REST controllers & MockMvc security tests (15/15 passing).
4. `feat(phase-9): integrate certificate issued notifications and atomicity tests` — `NotificationClient` extension, `CertificateIssuedListener`, and real DB rollback integration tests (9/9 passing).
5. `docs(phase-9): update Postman collection and Phase 9 documentation` — Postman folder 10 + environment variable `verificationCode` + implementation report & notes.

---

## 5. Verification & Test Results

| Service | Command | Result |
|---|---|---|
| `lms-service` | `mvn clean test -B` | **273/273** passed (`+25` new Phase 9 tests; 0 failures, 0 errors, 0 skipped) |
| `lms-service` | `mvn package -DskipTests -B` | **SUCCESS** |
| `notification-service` | `mvn clean test -B` | **9/9** passed (0 failures, 0 errors, 0 skipped) |
| `notification-service` | `mvn package -DskipTests -B` | **SUCCESS** |
| Postman JSON | `ConvertFrom-Json` validation | **VALID** (Collection + Environment) |

### New / Updated Phase 9 Test Coverage (+25 tests)
- `CertificateBuilderTest` (4 tests): valid immutable build, null/non-`PASSED` enrollment rejection, invalid verification code rejection, null/`< 60.00` grade & null `issuedAt` rejection.
- `VerificationCodeGeneratorTest` (1 test): 8-char `[A-Z0-9]` format and randomness.
- `CohortClosureServiceTest` (3 tests): `PASSED`/`FAILED` grading + duplicate code retry + `COMPLETED` transition + event publication; `404`/`409` guards; empty active enrollments completion.
- `CohortLeaderboardServiceTest` (3 tests): Java `Comparator` sort (`finalGrade` desc, `fullName` asc) + top-10 cap; cohort student vs outsider `403`; missing cohort `404`.
- `CertificateControllerTest` (2 tests): public `200` without JWT; unknown code `404`.
- `CohortLeaderboardControllerTest` (4 tests): `401` unauthenticated, `200` authorized, `403` forbidden, `404` missing cohort.
- `CohortControllerTest` (+4 tests, 9 total): `401` unauthenticated, `403` instructor, `200` admin closure, `409` non-`IN_PROGRESS`.
- `NotificationClientTest` (+1 test, 6 total): `sendCertificateIssuedAsync` URL, `X-Internal-Key`, and 5s timeout.
- `CohortClosureAtomicityIntegrationTest` (3 tests): full DB commit + `WITHDRAWN` untouched + `AFTER_COMMIT` notification + verification + leaderboard; mid-closure failure full DB rollback + 0 notifications; post-commit notification failure isolation.

---

## 6. Runtime Environment Limitations (Honest Disclosure)

- Automated integration tests execute against **H2 in Oracle compatibility mode** (`@ActiveProfiles("test")`), not a live Oracle AI Database 26ai Free instance, live Redis server, or local Docker Compose runtime.
- Live Oracle 26ai Free (`LMS` / `NOTIFY` schemas), live Redis, and end-to-end two-service Docker Compose runtime verification remain local/runtime verification steps outside automated unit/H2 CI tests.
