# Route LMS — Phase 11 Database Runtime & Compatibility Report (Corrective Pass)

**Date:** 2026-12-28  
**Live Database:** `Oracle AI Database 26ai Free Release 23.26.3.0.0 - Develop, Learn, and Run for Free` (`localhost:1521/FREEPDB1`)  
**Automated CI Test Database:** H2 2.3.232 in Oracle compatibility mode (`MODE=Oracle;DEFAULT_NULL_ORDERING=HIGH`)

---

## 1. Local Oracle Schema Drift Repaired

Executed safe, targeted DDL against local `LMS.SUBMISSIONS`:
```sql
ALTER TABLE submissions MODIFY (score NUMBER(12,2), final_score NUMBER(12,2));
```
Verified via `USER_TAB_COLUMNS`:
- **Before:** `SCORE=NUMBER(5,2)`, `FINAL_SCORE=NUMBER(5,2)`
- **After:** `SCORE=NUMBER(12,2)`, `FINAL_SCORE=NUMBER(12,2)` (`ORACLE_SUBMISSIONS_MIGRATION=SUCCESS`)

---

## 2. Live Hibernate `ddl-auto=validate` Verification (Both Services)

- **`notification-service` (port 8081, `dev` profile, `ddl-auto=validate`, `NOTIFY` schema):** Booted cleanly (`NOTIFY_STARTED=True`), validated `NOTIFICATIONS` table with zero schema errors.
- **`lms-service` (port 8080, `dev` profile, `ddl-auto=validate`, `LMS` schema):** Booted cleanly (`LMS_STARTED=True`), validated all 11 tables **AND `@Immutable CohortReportView` against live `LMS.COHORT_REPORT_VIEW`** with zero schema errors.

---

## 3. Live Oracle Bugs Discovered & Fixed

1. **`ORA-22848: cannot use CLOB type as comparison key`:**
   - Triggered on live `GET /api/v1/courses/1` against Oracle 26ai because `CourseRepository.findByIdWithInstructorAndTags` used `SELECT DISTINCT c` over `courses.description` (`CLOB`), and `CourseService.buildPublishedSpecification` used `query.distinct(true)` for tag filtering (H2 hides this error).
   - **Fix:** Removed `DISTINCT` from `findByIdWithInstructorAndTags` (Hibernate 6 deduplicates `JOIN FETCH` automatically) and replaced `query.distinct(true)` with a correlated `EXISTS` subquery. Verified live `GET /api/v1/courses/1` returns `200 OK` on Oracle 26ai.
2. **Live JPA `CohortReportRepository` Verification:**
   - Executed `GET /api/v1/admin/reports/cohorts?minEnrollments=1` against live `lms-service` + live Oracle 26ai `LMS.COHORT_REPORT_VIEW` → returned HTTP `200 OK` (`LIVE_ORACLE_JPA_REPORT_SUCCESS=True`).
