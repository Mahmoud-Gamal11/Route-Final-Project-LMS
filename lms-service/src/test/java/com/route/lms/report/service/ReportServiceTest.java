package com.route.lms.report.service;

import com.route.lms.report.dto.CohortReportResponse;
import com.route.lms.report.entity.CohortReportView;
import com.route.lms.report.repository.CohortReportRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReportServiceTest {

    @Mock
    private CohortReportRepository cohortReportRepository;

    private ReportService reportService;

    @BeforeEach
    void setUp() {
        reportService = new ReportService(cohortReportRepository);
    }

    @Test
    void delegatesValidThresholdToJpaRepositoryAndMapsViewToDto() {
        CohortReportView view = mock(CohortReportView.class);
        when(view.getCohortId()).thenReturn(10L);
        when(view.getCourseTitle()).thenReturn("Spring Boot");
        when(view.getCohortName()).thenReturn("Feb 2027");
        when(view.getEnrolledCount()).thenReturn(12L);
        when(view.getPassedCount()).thenReturn(10L);
        when(view.getAverageFinalGrade()).thenReturn(new BigDecimal("86.50"));

        when(cohortReportRepository.findByMinEnrollments(5L)).thenReturn(List.of(view));

        List<CohortReportResponse> result = reportService.getCohortReports(5);

        assertThat(result).containsExactly(
                new CohortReportResponse(10L, "Spring Boot", "Feb 2027", 12L, 10L, new BigDecimal("86.50"))
        );
        verify(cohortReportRepository).findByMinEnrollments(5L);
    }

    @Test
    void rejectsZeroOrNegativeMinEnrollments() {
        assertThatThrownBy(() -> reportService.getCohortReports(0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> reportService.getCohortReports(-3))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(cohortReportRepository);
    }
}
