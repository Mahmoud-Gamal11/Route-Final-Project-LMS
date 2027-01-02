-- ==============================================================================
-- V3__cohort_optimistic_locking_version.sql
-- Adds optimistic locking version column to LMS.COHORTS for Phase 12.2
-- (Last-Seat Protection — Bonus 5).
--
-- Required execution account & privileges (sole supported execution contract):
--   SYS AS SYSDBA connected to PDB FREEPDB1.
--   Why required: this script executes `ALTER SESSION SET CONTAINER = FREEPDB1`,
--   switches schema via `ALTER SESSION SET CURRENT_SCHEMA = lms`, and runs
--   `ALTER TABLE cohorts ADD (...)` against the LMS schema. The `lms` schema
--   user does NOT hold `SET CONTAINER` privilege and must NOT be used to run
--   this script directly.
--
-- Target database objects:
--   Connection container: FREEPDB1
--   Target schema owner:  LMS
--   Target table/column:  LMS.COHORTS.VERSION NUMBER(19) DEFAULT 0 NOT NULL
--   NOTIFY schema:        Unchanged (never touched)
--
-- One-time execution check (Precondition):
--   SELECT COUNT(*) AS version_col_exists
--   FROM dba_tab_columns
--   WHERE owner = 'LMS' AND table_name = 'COHORTS' AND column_name = 'VERSION';
--   -> Expected BEFORE running V3: 0
--   -> Expected AFTER running V3:  1 (do not re-run if already 1)
--
-- IMPORTANT WARNINGS:
--   - Oracle DDL (ALTER TABLE) causes an IMPLICIT COMMIT; this migration is NOT
--     transactionally reversible via SQL ROLLBACK.
--   - Take an Oracle Data Pump (expdp) backup of the LMS schema before running
--     in production.
--   - Never modifies the NOTIFY schema; never drops or truncates existing rows.
-- ==============================================================================

ALTER SESSION SET CONTAINER = FREEPDB1;
ALTER SESSION SET CURRENT_SCHEMA = lms;

ALTER TABLE cohorts ADD (version NUMBER(19) DEFAULT 0 NOT NULL);

-- ==============================================================================
-- Post-Migration Verification Queries
-- ==============================================================================
-- 1. Verify column definition (NUMBER(19), NOT NULL):
--    SELECT column_name, data_type, data_precision, nullable
--    FROM user_tab_columns
--    WHERE table_name = 'COHORTS' AND column_name = 'VERSION';
--
-- 2. Verify all existing cohorts received initial version 0:
--    SELECT COUNT(*) AS non_zero_or_null
--    FROM cohorts
--    WHERE version IS NULL OR version < 0;
--    -> Expected: 0
--
-- Recovery note:
--   Restore from the pre-migration Data Pump backup, or during a maintenance
--   window drop the column with `ALTER TABLE lms.cohorts DROP COLUMN version`
--   and redeploy the pre-Phase-12.2 application image.
