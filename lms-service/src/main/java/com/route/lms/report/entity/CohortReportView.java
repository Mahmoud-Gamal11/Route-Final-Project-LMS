package com.route.lms.report.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import org.hibernate.annotations.Immutable;

import java.math.BigDecimal;

@Entity
@Immutable
@Table(name = "cohort_report_view")
@Getter
public class CohortReportView {

    @Id
    @Column(name = "cohort_id", nullable = false, insertable = false, updatable = false)
    private Long cohortId;

    @Column(name = "course_title", nullable = false, insertable = false, updatable = false)
    private String courseTitle;

    @Column(name = "cohort_name", nullable = false, insertable = false, updatable = false)
    private String cohortName;

    @Column(name = "enrolled_count", nullable = false, insertable = false, updatable = false)
    private Long enrolledCount;

    @Column(name = "passed_count", nullable = false, insertable = false, updatable = false)
    private Long passedCount;

    @Column(name = "average_final_grade", insertable = false, updatable = false)
    private BigDecimal averageFinalGrade;

    protected CohortReportView() {
    }
}
