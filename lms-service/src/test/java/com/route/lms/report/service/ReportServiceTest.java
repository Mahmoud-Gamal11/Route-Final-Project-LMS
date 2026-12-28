package com.route.lms.report.service;

import com.route.lms.report.dao.CohortReportDao;
import com.route.lms.report.dto.CohortReportResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReportServiceTest {

    @Mock
    private CohortReportDao cohortReportDao;

    private ReportService reportService;

    @BeforeEach
    void setUp() {
        reportService = new ReportService(cohortReportDao);
    }

    @Test
    void delegatesValidThresholdToDao() {
        List<CohortReportResponse> expected = List.of(
                new CohortReportResponse(10L, "Spring Boot", "Feb 2027", 12L, 10L, new BigDecimal("86.50"))
        );
        when(cohortReportDao.findCohortReports(5)).thenReturn(expected);

        List<CohortReportResponse> result = reportService.getCohortReports(5);

        assertThat(result).isEqualTo(expected);
        verify(cohortReportDao).findCohortReports(5);
    }

    @Test
    void rejectsZeroOrNegativeMinEnrollments() {
        assertThatThrownBy(() -> reportService.getCohortReports(0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> reportService.getCohortReports(-3))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(cohortReportDao);
    }
}
