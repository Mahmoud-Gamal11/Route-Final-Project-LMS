-- ==============================================================================
-- 04-report-view.sql
-- Read-only reporting view in LMS schema
-- ==============================================================================

ALTER SESSION SET CONTAINER = FREEPDB1;
ALTER SESSION SET CURRENT_SCHEMA = lms;

CREATE OR REPLACE VIEW cohort_report_view AS
SELECT
    ch.id                                                                 AS cohort_id,
    c.title                                                               AS course_title,
    ch.name                                                               AS cohort_name,
    COUNT(CASE WHEN e.status IN ('ACTIVE', 'PASSED', 'FAILED') THEN 1 END) AS enrolled_count,
    COUNT(CASE WHEN e.status = 'PASSED' THEN 1 END)                       AS passed_count,
    ROUND(AVG(e.final_grade), 2)                                          AS average_final_grade
FROM cohorts ch
JOIN courses c ON c.id = ch.course_id
LEFT JOIN enrollments e ON e.cohort_id = ch.id
GROUP BY ch.id, c.title, ch.name;
