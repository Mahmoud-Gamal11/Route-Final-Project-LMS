package com.route.lms.report.dao;

import com.route.lms.report.dto.CohortReportResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public class CohortReportDao {

    private static final String COHORT_REPORT_SQL = """
            SELECT
                cohort_id,
                course_title,
                cohort_name,
                enrolled_count,
                passed_count,
                average_final_grade
            FROM cohort_report_view
            GROUP BY
                cohort_id,
                course_title,
                cohort_name,
                enrolled_count,
                passed_count,
                average_final_grade
            HAVING MAX(enrolled_count) >= ?
            ORDER BY
                average_final_grade DESC NULLS LAST,
                cohort_id ASC
            """;

    private static final RowMapper<CohortReportResponse> COHORT_REPORT_ROW_MAPPER = (rs, rowNum) ->
            new CohortReportResponse(
                    rs.getLong("cohort_id"),
                    rs.getString("course_title"),
                    rs.getString("cohort_name"),
                    rs.getLong("enrolled_count"),
                    rs.getLong("passed_count"),
                    rs.getBigDecimal("average_final_grade")
            );

    private final JdbcTemplate jdbcTemplate;

    public CohortReportDao(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<CohortReportResponse> findCohortReports(int minEnrollments) {
        return jdbcTemplate.query(COHORT_REPORT_SQL, COHORT_REPORT_ROW_MAPPER, minEnrollments);
    }
}
