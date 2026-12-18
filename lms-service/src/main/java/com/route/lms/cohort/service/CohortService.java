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
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class CohortService {

    private final CohortRepository cohortRepository;
    private final CourseRepository courseRepository;

    @Transactional
    public CohortResponse openCohort(OpenCohortRequest request) {
        Course course = courseRepository.findById(request.courseId())
                .orElseThrow(() -> new ResourceNotFoundException("COURSE_NOT_FOUND", "Course not found"));

        if (course.getStatus() != CourseStatus.PUBLISHED) {
            throw new ConflictException("COURSE_NOT_PUBLISHED", "Cohort can only be opened for a PUBLISHED course");
        }
        if (request.startDate() == null || request.endDate() == null
                || !request.endDate().isAfter(request.startDate())) {
            throw new BusinessRuleException("INVALID_DATE_RANGE", "End date must be after start date");
        }
        if (request.capacity() == null || request.capacity() < 1 || request.capacity() > 200) {
            throw new BusinessRuleException("INVALID_CAPACITY", "Capacity must be between 1 and 200");
        }

        Cohort cohort = new Cohort();
        cohort.setCourse(course);
        cohort.setName(request.name().trim());
        cohort.setStartDate(request.startDate());
        cohort.setEndDate(request.endDate());
        cohort.setCapacity(request.capacity());
        cohort.setStatus(CohortStatus.OPEN);

        Cohort saved = cohortRepository.save(cohort);
        log.info("Opened cohort id={} for courseId={}", saved.getId(), course.getId());
        return toResponse(saved);
    }

    @Transactional
    public CohortResponse updateStatus(Long cohortId, UpdateCohortStatusRequest request) {
        Cohort cohort = cohortRepository.findByIdWithCourseAndInstructor(cohortId)
                .orElseThrow(() -> new ResourceNotFoundException("COHORT_NOT_FOUND", "Cohort not found"));

        CohortStatus current = cohort.getStatus();
        CohortStatus target = request.status();

        if (!isAllowedTransition(current, target)) {
            throw new ConflictException(
                    "INVALID_COHORT_STATUS_TRANSITION",
                    "Cannot transition cohort status from " + current + " to " + target
            );
        }

        cohort.setStatus(target);
        Cohort saved = cohortRepository.save(cohort);
        log.info("Updated cohort id={} status {} -> {}", saved.getId(), current, target);
        return toResponse(saved);
    }

    private boolean isAllowedTransition(CohortStatus current, CohortStatus target) {
        if (target == null || target == CohortStatus.COMPLETED) {
            return false;
        }
        return switch (current) {
            case OPEN -> target == CohortStatus.IN_PROGRESS || target == CohortStatus.CANCELLED;
            case IN_PROGRESS -> target == CohortStatus.CANCELLED;
            case COMPLETED, CANCELLED -> false;
        };
    }

    private CohortResponse toResponse(Cohort cohort) {
        return new CohortResponse(
                cohort.getId(),
                cohort.getCourse().getId(),
                cohort.getCourse().getTitle(),
                cohort.getName(),
                cohort.getStartDate(),
                cohort.getEndDate(),
                cohort.getCapacity(),
                cohort.getStatus()
        );
    }
}
