# Phase 9 — Pre-Implementation Audit Report

**Date:** 2026-12-28  
**Verified Base Branch:** `main` @ `31966fa228ebd644117ac77065b24ebe7332332c` (PR #7 Phase 8.4 merge; CI Run [`#50873760468`](https://github.com/Mahmoud-Gamal11/Route-Final-Project-LMS/actions/runs/50873760468): `completed` / `success`)  
**Feature Branch:** `feature/phase-9-cohort-closure-certificates`  
**Authoritative Spec:** Official Route LMS PDF (Task 8, p. 11; Task 10, p. 12) + Approved UML v2.0

---

## 1. Existing Relevant Classes & Database Schema

- **Entities & Schema (`02-lms-schema.sql`):**
  - `certificates` table already exists (`id`, `enrollment_id` `UNIQUE`, `verification_code VARCHAR2(16)` `UNIQUE`, `final_grade NUMBER(5,2)`, `issued_at TIMESTAMP`). No SQL schema changes required; `ddl-auto=validate` preserved.
  - `enrollments` table has `final_grade NUMBER(5,2)` and `status IN ('ACTIVE','WITHDRAWN','PASSED','FAILED')`.
  - `cohorts` table has `status IN ('OPEN','IN_PROGRESS','COMPLETED','CANCELLED')`.
- **Existing Code Reused:**
  - `GradeCalculator` (Phase 8.1 — untouched, pure Java `BigDecimal` scale `2` `HALF_UP`).
  - `CohortRepository.findByIdWithCourseAndInstructor`.
  - `SecurityConfig.PUBLIC_ENDPOINTS` already permits `/api/v1/certificates/verify/**`.
  - `NotificationClient` (Java `HttpClient`, 5s timeout, virtual-thread executor, `Semaphore(5)`, `X-Internal-Key`, failure-isolated).
  - `notification-service` ALREADY handles `CERTIFICATE_ISSUED` in `InternalNotificationEvent.CertificateIssuedPayload` and `NotificationService.createFromEvent` (zero duplicate code needed in `notification-service`).

## 2. Planned Changes & New Classes

- **Modified:** `Certificate.java` (Builder pattern, immutable post-build, protected JPA constructor), `CertificateRepository.java`, `AssignmentRepository.java`, `SubmissionRepository.java`, `EnrollmentRepository.java`, `CohortController.java` (add `POST /{id}/close`), `NotificationClient.java` (add `sendCertificateIssuedAsync`), `postman/Route-LMS.postman_collection.json`, `postman/Route-LMS.postman_environment.json`, `docs/IMPLEMENTATION_NOTES.md`.
- **New Classes:** `VerificationCodeGenerator`, `CertificateIssued`, `CertificateIssuedListener`, `CohortClosureService`, `CohortClosureResponse`, `CertificateService`, `CertificateVerificationResponse`, `CertificateController`, `CohortLeaderboardService`, `LeaderboardEntryResponse`, `CohortLeaderboardController`.
- **Untouched:** `GradeCalculator.java`, `LatePolicyStrategy*`, `SubmissionService.java`, `notification-service` source code, `database/init/*.sql`.

## 3. Risks & Traceability Plan

- **Atomicity Risk:** Partial failure during certificate generation/persistence must roll back all enrollment grades, status changes, certificates, and cohort status, and must NEVER dispatch `CertificateIssued` notifications. Verified with a real non-`@Transactional` Spring Boot rollback integration test.
- **SQL Sorting Prohibition:** Leaderboard queries must NOT contain `ORDER BY`; sorting is implemented strictly in Java using `Comparator` (`finalGrade` desc, `fullName` asc, top 10).
- **Verification Code Collisions:** `VerificationCodeGenerator` uses `SecureRandom` (`[A-Z0-9]{8}`), bounded retry (max 10 attempts) + DB unique constraint `uq_certificates_code`.
