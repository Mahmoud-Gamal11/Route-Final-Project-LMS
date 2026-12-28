package com.route.lms.report.repository;

import com.route.lms.report.entity.CohortReportView;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.List;

/**
 * Read-only Spring Data JPA repository over {@code cohort_report_view}.
 * Extends {@link Repository} directly so write methods ({@code save}/{@code delete}) are never exposed.
 */
public interface CohortReportRepository extends Repository<CohortReportView, Long> {

    @Query("""
            SELECT r
            FROM CohortReportView r
            WHERE r.enrolledCount >= :minEnrollments
            ORDER BY CASE WHEN r.averageFinalGrade IS NULL THEN 1 ELSE 0 END ASC,
                     r.averageFinalGrade DESC,
                     r.cohortId ASC
            """)
    List<CohortReportView> findByMinEnrollments(@Param("minEnrollments") long minEnrollments);
}
