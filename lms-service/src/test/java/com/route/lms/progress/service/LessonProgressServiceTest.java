package com.route.lms.progress.service;

import com.route.lms.cohort.entity.Cohort;
import com.route.lms.cohort.entity.CohortStatus;
import com.route.lms.common.exception.ConflictException;
import com.route.lms.common.exception.ResourceNotFoundException;
import com.route.lms.course.entity.Course;
import com.route.lms.enrollment.entity.Enrollment;
import com.route.lms.enrollment.entity.EnrollmentStatus;
import com.route.lms.enrollment.repository.EnrollmentRepository;
import com.route.lms.lesson.entity.Lesson;
import com.route.lms.lesson.repository.LessonRepository;
import com.route.lms.progress.dto.LessonProgressResponse;
import com.route.lms.progress.entity.LessonProgress;
import com.route.lms.progress.repository.LessonProgressRepository;
import com.route.lms.user.entity.Role;
import com.route.lms.user.entity.User;
import com.route.lms.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LessonProgressServiceTest {

    @Mock private LessonProgressRepository lessonProgressRepository;
    @Mock private EnrollmentRepository enrollmentRepository;
    @Mock private LessonRepository lessonRepository;
    @Mock private UserRepository userRepository;

    private LessonProgressService service;
    private User student;
    private User otherStudent;
    private Course course;
    private Course otherCourse;
    private Cohort cohort;
    private Enrollment enrollment;
    private Lesson lesson;

    @BeforeEach
    void setUp() {
        service = new LessonProgressService(
                lessonProgressRepository,
                enrollmentRepository,
                lessonRepository,
                userRepository
        );
        student = user(1L, "student@route.com");
        otherStudent = user(2L, "other@route.com");

        course = new Course();
        course.setId(10L);
        otherCourse = new Course();
        otherCourse.setId(20L);

        cohort = new Cohort();
        cohort.setId(30L);
        cohort.setCourse(course);
        cohort.setStatus(CohortStatus.IN_PROGRESS);

        enrollment = new Enrollment();
        enrollment.setId(15L);
        enrollment.setStudent(student);
        enrollment.setCohort(cohort);
        enrollment.setStatus(EnrollmentStatus.ACTIVE);

        lesson = new Lesson();
        lesson.setId(7L);
        lesson.setCourse(course);
        lesson.setTitle("Introduction to Java");
    }

    @Test
    void completeLessonFirstTimeCreatesRecord() {
        when(enrollmentRepository.findByIdWithStudentAndCohortAndCourse(15L)).thenReturn(Optional.of(enrollment));
        when(userRepository.findByEmail("student@route.com")).thenReturn(Optional.of(student));
        when(lessonRepository.findById(7L)).thenReturn(Optional.of(lesson));
        when(lessonProgressRepository.findByEnrollmentIdAndLessonId(15L, 7L)).thenReturn(Optional.empty());
        when(lessonProgressRepository.saveAndFlush(any(LessonProgress.class))).thenAnswer(inv -> {
            LessonProgress lp = inv.getArgument(0);
            lp.setId(101L);
            return lp;
        });

        LessonProgressResponse res = service.completeLesson(15L, 7L, "student@route.com");

        assertThat(res.id()).isEqualTo(101L);
        assertThat(res.enrollmentId()).isEqualTo(15L);
        assertThat(res.lessonId()).isEqualTo(7L);
        assertThat(res.lessonTitle()).isEqualTo("Introduction to Java");
        assertThat(res.completedAt()).isNotNull();
        verify(lessonProgressRepository).saveAndFlush(any(LessonProgress.class));
    }

    @Test
    void completeLessonWhenAlreadyCompletedReturnsExistingWithoutInsert() {
        LessonProgress existing = new LessonProgress();
        existing.setId(101L);
        existing.setEnrollment(enrollment);
        existing.setLesson(lesson);
        existing.setCompletedAt(LocalDateTime.of(2026, 12, 18, 10, 0));

        when(enrollmentRepository.findByIdWithStudentAndCohortAndCourse(15L)).thenReturn(Optional.of(enrollment));
        when(userRepository.findByEmail("student@route.com")).thenReturn(Optional.of(student));
        when(lessonRepository.findById(7L)).thenReturn(Optional.of(lesson));
        when(lessonProgressRepository.findByEnrollmentIdAndLessonId(15L, 7L)).thenReturn(Optional.of(existing));

        LessonProgressResponse res = service.completeLesson(15L, 7L, "student@route.com");

        assertThat(res.id()).isEqualTo(101L);
        assertThat(res.completedAt()).isEqualTo(LocalDateTime.of(2026, 12, 18, 10, 0));
        verify(lessonProgressRepository, never()).saveAndFlush(any());
    }

    @Test
    void completeLessonHandlesConcurrentUniqueConstraintViolationGracefully() {
        LessonProgress existing = new LessonProgress();
        existing.setId(101L);
        existing.setEnrollment(enrollment);
        existing.setLesson(lesson);
        existing.setCompletedAt(LocalDateTime.now());

        when(enrollmentRepository.findByIdWithStudentAndCohortAndCourse(15L)).thenReturn(Optional.of(enrollment));
        when(userRepository.findByEmail("student@route.com")).thenReturn(Optional.of(student));
        when(lessonRepository.findById(7L)).thenReturn(Optional.of(lesson));
        when(lessonProgressRepository.findByEnrollmentIdAndLessonId(15L, 7L))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(existing));
        when(lessonProgressRepository.saveAndFlush(any(LessonProgress.class)))
                .thenThrow(new DataIntegrityViolationException("uq_progress_enrollment_lesson"));

        LessonProgressResponse res = service.completeLesson(15L, 7L, "student@route.com");

        assertThat(res.id()).isEqualTo(101L);
    }

    @Test
    void completeLessonThrows404WhenEnrollmentMissing() {
        when(enrollmentRepository.findByIdWithStudentAndCohortAndCourse(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.completeLesson(99L, 7L, "student@route.com"))
                .isInstanceOf(ResourceNotFoundException.class)
                .extracting("code").isEqualTo("ENROLLMENT_NOT_FOUND");
    }

    @Test
    void completeLessonThrowsAccessDeniedWhenNotOwner() {
        when(enrollmentRepository.findByIdWithStudentAndCohortAndCourse(15L)).thenReturn(Optional.of(enrollment));
        when(userRepository.findByEmail("other@route.com")).thenReturn(Optional.of(otherStudent));

        assertThatThrownBy(() -> service.completeLesson(15L, 7L, "other@route.com"))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void completeLessonThrows409WhenEnrollmentNotActive() {
        enrollment.setStatus(EnrollmentStatus.WITHDRAWN);
        when(enrollmentRepository.findByIdWithStudentAndCohortAndCourse(15L)).thenReturn(Optional.of(enrollment));
        when(userRepository.findByEmail("student@route.com")).thenReturn(Optional.of(student));

        assertThatThrownBy(() -> service.completeLesson(15L, 7L, "student@route.com"))
                .isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("ENROLLMENT_NOT_ACTIVE");
    }

    @Test
    void completeLessonThrows409WhenCohortNotInProgress() {
        cohort.setStatus(CohortStatus.OPEN);
        when(enrollmentRepository.findByIdWithStudentAndCohortAndCourse(15L)).thenReturn(Optional.of(enrollment));
        when(userRepository.findByEmail("student@route.com")).thenReturn(Optional.of(student));

        assertThatThrownBy(() -> service.completeLesson(15L, 7L, "student@route.com"))
                .isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("COHORT_NOT_IN_PROGRESS");
    }

    @Test
    void completeLessonThrows404WhenLessonMissing() {
        when(enrollmentRepository.findByIdWithStudentAndCohortAndCourse(15L)).thenReturn(Optional.of(enrollment));
        when(userRepository.findByEmail("student@route.com")).thenReturn(Optional.of(student));
        when(lessonRepository.findById(999L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.completeLesson(15L, 999L, "student@route.com"))
                .isInstanceOf(ResourceNotFoundException.class)
                .extracting("code").isEqualTo("LESSON_NOT_FOUND");
    }

    @Test
    void completeLessonThrows409WhenLessonBelongsToDifferentCourse() {
        lesson.setCourse(otherCourse);
        when(enrollmentRepository.findByIdWithStudentAndCohortAndCourse(15L)).thenReturn(Optional.of(enrollment));
        when(userRepository.findByEmail("student@route.com")).thenReturn(Optional.of(student));
        when(lessonRepository.findById(7L)).thenReturn(Optional.of(lesson));

        assertThatThrownBy(() -> service.completeLesson(15L, 7L, "student@route.com"))
                .isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("LESSON_NOT_IN_COURSE");
    }

    @Test
    void progressPercentageCalculationCoversAllCases() {
        assertThat(LessonProgressService.calculateProgressPercentage(0, 10)).isZero();
        assertThat(LessonProgressService.calculateProgressPercentage(1, 10)).isEqualTo(10);
        assertThat(LessonProgressService.calculateProgressPercentage(2, 10)).isEqualTo(20);
        assertThat(LessonProgressService.calculateProgressPercentage(5, 10)).isEqualTo(50);
        assertThat(LessonProgressService.calculateProgressPercentage(10, 10)).isEqualTo(100);
        assertThat(LessonProgressService.calculateProgressPercentage(0, 0)).isZero();
        assertThat(LessonProgressService.calculateProgressPercentage(1, 3)).isEqualTo(33);
        assertThat(LessonProgressService.calculateProgressPercentage(2, 3)).isEqualTo(67);
    }

    private static User user(Long id, String email) {
        User u = new User();
        u.setId(id);
        u.setEmail(email);
        u.setFullName("Student " + id);
        u.setRole(Role.STUDENT);
        return u;
    }
}
