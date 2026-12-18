package com.route.lms.progress.service;

import com.route.lms.cohort.entity.CohortStatus;
import com.route.lms.common.exception.ConflictException;
import com.route.lms.common.exception.ResourceNotFoundException;
import com.route.lms.enrollment.entity.Enrollment;
import com.route.lms.enrollment.entity.EnrollmentStatus;
import com.route.lms.enrollment.repository.EnrollmentRepository;
import com.route.lms.lesson.entity.Lesson;
import com.route.lms.lesson.repository.LessonRepository;
import com.route.lms.progress.dto.LessonProgressResponse;
import com.route.lms.progress.entity.LessonProgress;
import com.route.lms.progress.repository.LessonProgressRepository;
import com.route.lms.user.entity.User;
import com.route.lms.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class LessonProgressService {

    private final LessonProgressRepository lessonProgressRepository;
    private final EnrollmentRepository enrollmentRepository;
    private final LessonRepository lessonRepository;
    private final UserRepository userRepository;

    public LessonProgressResponse completeLesson(Long enrollmentId, Long lessonId, String studentEmail) {
        Enrollment enrollment = enrollmentRepository.findByIdWithStudentAndCohortAndCourse(enrollmentId)
                .orElseThrow(() -> new ResourceNotFoundException("ENROLLMENT_NOT_FOUND", "Enrollment not found"));

        User currentUser = loadUserByEmail(studentEmail);
        if (!enrollment.getStudent().getId().equals(currentUser.getId())) {
            throw new AccessDeniedException("You do not have permission to complete lessons for this enrollment");
        }

        if (enrollment.getStatus() != EnrollmentStatus.ACTIVE) {
            throw new ConflictException("ENROLLMENT_NOT_ACTIVE", "Enrollment is not active");
        }

        if (enrollment.getCohort().getStatus() != CohortStatus.IN_PROGRESS) {
            throw new ConflictException("COHORT_NOT_IN_PROGRESS", "Cohort is not currently in progress");
        }

        Lesson lesson = lessonRepository.findById(lessonId)
                .orElseThrow(() -> new ResourceNotFoundException("LESSON_NOT_FOUND", "Lesson not found"));

        Long enrolledCourseId = enrollment.getCohort().getCourse().getId();
        if (!lesson.getCourse().getId().equals(enrolledCourseId)) {
            throw new ConflictException(
                    "LESSON_NOT_IN_COURSE",
                    "Lesson does not belong to the enrolled course"
            );
        }

        Optional<LessonProgress> existing = lessonProgressRepository
                .findByEnrollmentIdAndLessonId(enrollmentId, lessonId);
        if (existing.isPresent()) {
            return toResponse(existing.get(), lesson.getTitle());
        }

        LessonProgress progress = new LessonProgress();
        progress.setEnrollment(enrollment);
        progress.setLesson(lesson);
        progress.setCompletedAt(LocalDateTime.now());

        try {
            LessonProgress saved = lessonProgressRepository.saveAndFlush(progress);
            log.info("Completed lessonId={} for enrollmentId={}", lessonId, enrollmentId);
            return toResponse(saved, lesson.getTitle());
        } catch (DataIntegrityViolationException ex) {
            LessonProgress concurrent = lessonProgressRepository
                    .findByEnrollmentIdAndLessonId(enrollmentId, lessonId)
                    .orElseThrow(() -> ex);
            return toResponse(concurrent, lesson.getTitle());
        }
    }

    public static int calculateProgressPercentage(long completedLessons, long totalLessons) {
        if (totalLessons <= 0 || completedLessons <= 0) {
            return 0;
        }
        int percentage = (int) Math.round((completedLessons * 100.0) / totalLessons);
        return Math.min(percentage, 100);
    }

    private User loadUserByEmail(String email) {
        String normalized = email.trim().toLowerCase(Locale.ROOT);
        return userRepository.findByEmail(normalized)
                .orElseThrow(() -> new ResourceNotFoundException("Authenticated user not found"));
    }

    private LessonProgressResponse toResponse(LessonProgress progress, String lessonTitle) {
        return new LessonProgressResponse(
                progress.getId(),
                progress.getEnrollment().getId(),
                progress.getLesson().getId(),
                lessonTitle,
                progress.getCompletedAt()
        );
    }
}
