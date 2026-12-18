package com.route.lms.cohort.service;

import com.route.lms.cohort.dto.CohortResponse;
import com.route.lms.cohort.dto.OpenCohortRequest;
import com.route.lms.cohort.dto.UpdateCohortStatusRequest;
import com.route.lms.cohort.entity.Cohort;
import com.route.lms.cohort.entity.CohortStatus;
import com.route.lms.cohort.repository.CohortRepository;
import com.route.lms.common.exception.BusinessRuleException;
import com.route.lms.common.exception.ConflictException;
import com.route.lms.common.exception.ResourceNotFoundException;
import com.route.lms.course.entity.Course;
import com.route.lms.course.entity.CourseStatus;
import com.route.lms.course.repository.CourseRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CohortServiceTest {

    @Mock
    private CohortRepository cohortRepository;

    @Mock
    private CourseRepository courseRepository;

    private CohortService cohortService;
    private Course publishedCourse;

    @BeforeEach
    void setUp() {
        cohortService = new CohortService(cohortRepository, courseRepository);
        publishedCourse = new Course();
        publishedCourse.setId(1L);
        publishedCourse.setTitle("Spring Boot");
        publishedCourse.setStatus(CourseStatus.PUBLISHED);
    }

    @Test
    void openCohortSuccess() {
        when(courseRepository.findById(1L)).thenReturn(Optional.of(publishedCourse));
        when(cohortRepository.save(any(Cohort.class))).thenAnswer(inv -> {
            Cohort c = inv.getArgument(0);
            c.setId(10L);
            return c;
        });

        CohortResponse res = cohortService.openCohort(new OpenCohortRequest(
                1L, "Spring Boot - Feb 2027", LocalDate.of(2027, 2, 1), LocalDate.of(2027, 4, 1), 30
        ));

        assertThat(res.id()).isEqualTo(10L);
        assertThat(res.status()).isEqualTo(CohortStatus.OPEN);
        assertThat(res.capacity()).isEqualTo(30);
        assertThat(res.courseTitle()).isEqualTo("Spring Boot");
    }

    @Test
    void openCohortWhenCourseNotFoundThrows404() {
        when(courseRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> cohortService.openCohort(new OpenCohortRequest(
                99L, "Cohort", LocalDate.of(2027, 2, 1), LocalDate.of(2027, 4, 1), 30
        )))
                .isInstanceOf(ResourceNotFoundException.class)
                .extracting("code").isEqualTo("COURSE_NOT_FOUND");
    }

    @Test
    void openCohortWhenCourseNotPublishedThrows409() {
        publishedCourse.setStatus(CourseStatus.DRAFT);
        when(courseRepository.findById(1L)).thenReturn(Optional.of(publishedCourse));

        assertThatThrownBy(() -> cohortService.openCohort(new OpenCohortRequest(
                1L, "Cohort", LocalDate.of(2027, 2, 1), LocalDate.of(2027, 4, 1), 30
        )))
                .isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("COURSE_NOT_PUBLISHED");
        verify(cohortRepository, never()).save(any());
    }

    @Test
    void openCohortInvalidDateRangeThrowsBusinessRule() {
        when(courseRepository.findById(1L)).thenReturn(Optional.of(publishedCourse));

        assertThatThrownBy(() -> cohortService.openCohort(new OpenCohortRequest(
                1L, "Cohort", LocalDate.of(2027, 4, 1), LocalDate.of(2027, 2, 1), 30
        )))
                .isInstanceOf(BusinessRuleException.class)
                .extracting("code").isEqualTo("INVALID_DATE_RANGE");
    }

    @Test
    void openCohortCapacityBelowOneThrowsBusinessRule() {
        when(courseRepository.findById(1L)).thenReturn(Optional.of(publishedCourse));

        assertThatThrownBy(() -> cohortService.openCohort(new OpenCohortRequest(
                1L, "Cohort", LocalDate.of(2027, 2, 1), LocalDate.of(2027, 4, 1), 0
        )))
                .isInstanceOf(BusinessRuleException.class)
                .extracting("code").isEqualTo("INVALID_CAPACITY");
    }

    @Test
    void openCohortCapacityAbove200ThrowsBusinessRule() {
        when(courseRepository.findById(1L)).thenReturn(Optional.of(publishedCourse));

        assertThatThrownBy(() -> cohortService.openCohort(new OpenCohortRequest(
                1L, "Cohort", LocalDate.of(2027, 2, 1), LocalDate.of(2027, 4, 1), 201
        )))
                .isInstanceOf(BusinessRuleException.class)
                .extracting("code").isEqualTo("INVALID_CAPACITY");
    }

    @Test
    void transitionOpenToInProgressSucceeds() {
        Cohort cohort = cohort(CohortStatus.OPEN);
        when(cohortRepository.findByIdWithCourseAndInstructor(10L)).thenReturn(Optional.of(cohort));
        when(cohortRepository.save(any(Cohort.class))).thenAnswer(inv -> inv.getArgument(0));

        CohortResponse res = cohortService.updateStatus(10L, new UpdateCohortStatusRequest(CohortStatus.IN_PROGRESS));
        assertThat(res.status()).isEqualTo(CohortStatus.IN_PROGRESS);
    }

    @Test
    void transitionOpenToCancelledSucceeds() {
        Cohort cohort = cohort(CohortStatus.OPEN);
        when(cohortRepository.findByIdWithCourseAndInstructor(10L)).thenReturn(Optional.of(cohort));
        when(cohortRepository.save(any(Cohort.class))).thenAnswer(inv -> inv.getArgument(0));

        CohortResponse res = cohortService.updateStatus(10L, new UpdateCohortStatusRequest(CohortStatus.CANCELLED));
        assertThat(res.status()).isEqualTo(CohortStatus.CANCELLED);
    }

    @Test
    void transitionInProgressToCancelledSucceeds() {
        Cohort cohort = cohort(CohortStatus.IN_PROGRESS);
        when(cohortRepository.findByIdWithCourseAndInstructor(10L)).thenReturn(Optional.of(cohort));
        when(cohortRepository.save(any(Cohort.class))).thenAnswer(inv -> inv.getArgument(0));

        CohortResponse res = cohortService.updateStatus(10L, new UpdateCohortStatusRequest(CohortStatus.CANCELLED));
        assertThat(res.status()).isEqualTo(CohortStatus.CANCELLED);
    }

    @Test
    void invalidTransitionCancelledToOpenThrows409() {
        Cohort cohort = cohort(CohortStatus.CANCELLED);
        when(cohortRepository.findByIdWithCourseAndInstructor(10L)).thenReturn(Optional.of(cohort));

        assertThatThrownBy(() -> cohortService.updateStatus(10L, new UpdateCohortStatusRequest(CohortStatus.OPEN)))
                .isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("INVALID_COHORT_STATUS_TRANSITION");
    }

    @Test
    void completedCannotBeSetManually() {
        Cohort cohort = cohort(CohortStatus.IN_PROGRESS);
        when(cohortRepository.findByIdWithCourseAndInstructor(10L)).thenReturn(Optional.of(cohort));

        assertThatThrownBy(() -> cohortService.updateStatus(10L, new UpdateCohortStatusRequest(CohortStatus.COMPLETED)))
                .isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("INVALID_COHORT_STATUS_TRANSITION");
        verify(cohortRepository, never()).save(any());
    }

    private Cohort cohort(CohortStatus status) {
        Cohort c = new Cohort();
        c.setId(10L);
        c.setCourse(publishedCourse);
        c.setName("Spring Boot - Feb 2027");
        c.setStartDate(LocalDate.of(2027, 2, 1));
        c.setEndDate(LocalDate.of(2027, 4, 1));
        c.setCapacity(30);
        c.setStatus(status);
        return c;
    }
}
