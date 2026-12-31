-- ==============================================================================
-- V2__constraints_and_boolean_migration.sql
-- Data-preserving migration for EXISTING Oracle 23ai / 26ai databases.
--
-- Required execution account:
--   SYS AS SYSDBA (or a DBA account with SET CONTAINER, ALTER SESSION, and DDL
--   privileges across both LMS and NOTIFY schemas in FREEPDB1).
--
-- Changes applied:
--   1. Adds non-negative CHECK constraints on LMS.SUBMISSIONS (score, final_score)
--      and 0..100 CHECK constraints on LMS.ENROLLMENTS & LMS.CERTIFICATES (final_grade).
--   2. Migrates LMS.SUBMISSIONS.IS_LATE and NOTIFY.NOTIFICATIONS.IS_READ from
--      NUMBER(1) (0/1) to native Oracle 23ai/26ai BOOLEAN by adding temporary
--      BOOLEAN columns, copying all existing values, and then dropping the old
--      NUMBER(1) columns and renaming the BOOLEAN columns in place.
--   3. Preserves LMS.SUBMISSIONS.SCORE and FINAL_SCORE as NUMBER(12,2) to support
--      assignments.max_score NUMBER(10) up to 9,999,999,999.
--
-- IMPORTANT WARNINGS:
--   - Oracle DDL statements (ALTER TABLE, DROP COLUMN, RENAME COLUMN, DROP/CREATE INDEX)
--     perform IMPLICIT COMMITS. This migration is NOT transactionally reversible
--     with a SQL ROLLBACK.
--   - Run Step 0 (Pre-Migration Validation Queries) FIRST and resolve any invalid
--     rows before applying Steps 1 and 2.
--   - Take an Oracle Data Pump (expdp) backup of LMS and NOTIFY before executing.
-- ==============================================================================

-- ==============================================================================
-- STEP 0: PRE-MIGRATION VALIDATION QUERIES (MUST ALL RETURN 0 BEFORE PROCEEDING)
-- ==============================================================================
-- Run in LMS schema:
--   SELECT COUNT(*) AS invalid_sub_scores       FROM lms.submissions  WHERE score < 0 OR final_score < 0;
--   SELECT COUNT(*) AS invalid_enrollment_grade FROM lms.enrollments  WHERE final_grade IS NOT NULL AND (final_grade < 0 OR final_grade > 100);
--   SELECT COUNT(*) AS invalid_cert_grade       FROM lms.certificates WHERE final_grade < 0 OR final_grade > 100;
--   SELECT COUNT(*) AS invalid_is_late          FROM lms.submissions  WHERE is_late NOT IN (0, 1) OR is_late IS NULL;
--
-- Run in NOTIFY schema:
--   SELECT COUNT(*) AS invalid_is_read          FROM notify.notifications WHERE is_read NOT IN (0, 1) OR is_read IS NULL;

-- ==============================================================================
-- STEP 1: LMS SCHEMA MIGRATION
-- ==============================================================================
ALTER SESSION SET CONTAINER = FREEPDB1;
ALTER SESSION SET CURRENT_SCHEMA = lms;

-- 1a. Add numeric range CHECK constraints
ALTER TABLE enrollments
    ADD CONSTRAINT chk_enrollments_final_grade
    CHECK (final_grade IS NULL OR final_grade BETWEEN 0 AND 100);

ALTER TABLE submissions
    ADD CONSTRAINT chk_submissions_score
    CHECK (score IS NULL OR score >= 0);

ALTER TABLE submissions
    ADD CONSTRAINT chk_submissions_final_score
    CHECK (final_score IS NULL OR final_score >= 0);

ALTER TABLE certificates
    ADD CONSTRAINT chk_certificates_final_grade
    CHECK (final_grade BETWEEN 0 AND 100);

-- 1b. Non-destructive NUMBER(1) -> BOOLEAN migration for submissions.is_late
ALTER TABLE submissions ADD (is_late_bool BOOLEAN DEFAULT FALSE NOT NULL);
UPDATE submissions SET is_late_bool = CASE WHEN is_late = 1 THEN TRUE ELSE FALSE END;
COMMIT;
ALTER TABLE submissions DROP CONSTRAINT chk_submissions_is_late;
ALTER TABLE submissions DROP COLUMN is_late;
ALTER TABLE submissions RENAME COLUMN is_late_bool TO is_late;

-- ==============================================================================
-- STEP 2: NOTIFY SCHEMA MIGRATION
-- ==============================================================================
ALTER SESSION SET CURRENT_SCHEMA = notify;

-- Non-destructive NUMBER(1) -> BOOLEAN migration for notifications.is_read
DROP INDEX idx_notifications_user_read;
ALTER TABLE notifications ADD (is_read_bool BOOLEAN DEFAULT FALSE NOT NULL);
UPDATE notifications SET is_read_bool = CASE WHEN is_read = 1 THEN TRUE ELSE FALSE END;
COMMIT;
ALTER TABLE notifications DROP CONSTRAINT chk_notifications_is_read;
ALTER TABLE notifications DROP COLUMN is_read;
ALTER TABLE notifications RENAME COLUMN is_read_bool TO is_read;
CREATE INDEX idx_notifications_user_read ON notifications (user_id, is_read, created_at DESC);

-- ==============================================================================
-- RECOVERY & ROLLBACK LIMITATIONS
-- ==============================================================================
-- Because every DDL statement in Oracle triggers an implicit commit and the old
-- NUMBER(1) columns are dropped after copying into temporary BOOLEAN columns,
-- this migration CANNOT be reversed with a SQL ROLLBACK.
--
-- Primary recovery path:
--   Restore the LMS and NOTIFY schemas from the pre-migration Oracle Data Pump
--   (expdp) backup using impdp (TABLE_EXISTS_ACTION=REPLACE) and redeploy the
--   previous application version.
--
-- Alternative manual schema downgrade (maintenance window):
--   Drop the added CHECK constraints with ALTER TABLE ... DROP CONSTRAINT, and
--   perform the inverse temp-column swap (add NUMBER(1), copy CASE WHEN col
--   THEN 1 ELSE 0 END, drop BOOLEAN column, rename NUMBER(1) column, rebuild
--   NOTIFY.IDX_NOTIFICATIONS_USER_READ).
