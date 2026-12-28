# Route LMS — Phase 11.3 Database Runtime & Compatibility Report

**Date:** 2026-12-28  
**Target Live Database:** Local Oracle AI Database 26ai Free (`localhost:1521/FREEPDB1`)  
**Automated CI Test Database:** H2 2.3.232 in Oracle compatibility mode (`MODE=Oracle;DEFAULT_NULL_ORDERING=HIGH`)

---

## 1. Live Oracle 26ai Verification Results

Executed directly against `jdbc:oracle:thin:@//localhost:1521/FREEPDB1` using `ojdbc11` (`23.5.0.24.07`):

- **Oracle Banner:** `Oracle AI Database 26ai Free Release 23.26.3.0.0 - Develop, Learn, and Run for Free`
- **`LMS` Schema Tables (11/11 present):**
  `ASSIGNMENTS`, `CERTIFICATES`, `COHORTS`, `COURSES`, `COURSE_TAGS`, `ENROLLMENTS`, `LESSONS`, `LESSON_PROGRESS`, `SUBMISSIONS`, `TAGS`, `USERS`
- **`LMS` Schema Views (1/1 present):**
  `COHORT_REPORT_VIEW`
- **`NOTIFY` Schema Tables (1/1 present):**
  `NOTIFICATIONS` (strictly isolated; zero cross-schema foreign keys)
- **Live Phase 10 Spring JDBC Reporting SQL Verification:**
  - Executed the exact `CohortReportDao` parameterized SQL (`SELECT ... FROM cohort_report_view GROUP BY ... HAVING MAX(enrolled_count) >= ? ORDER BY average_final_grade DESC NULLS LAST, cohort_id ASC`) against live `LMS.COHORT_REPORT_VIEW`.
  - **Result:** `ORACLE_PHASE10_SQL_OK=true`, returned seeded cohort row (`cohort_id=1`, `Java 21 Fundamentals`, `Java 21 - Feb 2027`, `enrolled=0`, `passed=0`, `avg=null`) with zero syntax or type-mapping errors.

---

## 2. Live Local Schema Drift Detected (Action for Local Dev DB)

On the local Oracle instance created during Phase 1–3, `lms.submissions.score` and `lms.submissions.final_score` are still `NUMBER(5,2)`, whereas `database/init/02-lms-schema.sql` and `Submission.java` were hardened in Phase 8.4 to `NUMBER(12,2)` to safely support full `NUMBER(10)` assignment scores.

**Reproducible Fix for Existing Local Oracle DBs (fresh Docker Compose volumes already get `NUMBER(12,2)` from `02-lms-schema.sql`):**
```sql
ALTER SESSION SET CONTAINER = FREEPDB1;
ALTER TABLE lms.submissions MODIFY (score NUMBER(12,2), final_score NUMBER(12,2));
```

---

## 3. Hibernate `ddl-auto=validate` & H2 Limitations

- Both `lms-service` and `notification-service` enforce `spring.jpa.hibernate.ddl-auto=validate` in `dev` and `prod` profiles.
- Automated Maven/CI tests run against H2 Oracle mode (`application-test.yml` uses `ddl-auto: create-drop` plus `lms-service/src/test/resources/sql/cohort-report-view-h2.sql` to initialize `cohort_report_view`).
- H2 Oracle mode does not replace live Oracle `ddl-auto=validate` startup checks; after running the `ALTER TABLE` above on the local Oracle DB, boot both services with `.\scripts\run-local.ps1 -Service notification` and `.\scripts\run-local.ps1 -Service lms` to verify full runtime startup.
