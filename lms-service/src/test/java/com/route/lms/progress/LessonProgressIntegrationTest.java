package com.route.lms.progress;

import com.route.lms.cohort.entity.Cohort;
import com.route.lms.cohort.entity.CohortStatus;
import com.route.lms.cohort.repository.CohortRepository;
import com.route.lms.course.entity.Course;
import com.route.lms.course.entity.CourseLevel;
import com.route.lms.course.entity.CourseStatus;
import com.route.lms.course.repository.CourseRepository;
import com.route.lms.enrollment.dto.MyEnrollmentResponse;
import com.route.lms.enrollment.entity.Enrollment;
import com.route.lms.enrollment.entity.EnrollmentStatus;
import com.route.lms.enrollment.repository.EnrollmentRepository;
import com.route.lms.enrollment.service.EnrollmentService;
import com.route.lms.lesson.entity.Lesson;
import com.route.lms.lesson.repository.LessonRepository;
import com.route.lms.progress.dto.LessonProgressResponse;
import com.route.lms.progress.repository.LessonProgressRepository;
import com.route.lms.progress.service.LessonProgressService;
import com.route.lms.user.entity.Role;
import com.route.lms.user.entity.User;
import com.route.lms.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class LessonProgressIntegrationTest {

    @Autowired private LessonProgressService lessonProgressService;
    @Autowired private EnrollmentService enrollmentService;
    @Autowired private LessonProgressRepository lessonProgressRepository;
    @Autowired private EnrollmentRepository enrollmentRepository;
    @Autowired private CohortRepository cohortRepository;
    @Autowired private LessonRepository lessonRepository;
    @Autowired private CourseRepository courseRepository;
    @Autowired private UserRepository userRepository;

    private User student;
    private Enrollment enrollment;
    private Lesson lesson1;
    private Lesson lesson2;

    @BeforeEach
    void setUp() {
        cleanup();
        User instructor = saveUser("Instructor", "inst@route.com", Role.INSTRUCTOR);
        student = saveUser("Student", "student@route.com", Role.STUDENT);

        Course course = new Course();
        course.setTitle("Spring Boot");
        course.setDescription("Desc");
        course.setLevel(CourseLevel.BEGINNER);
        course.setStatus(CourseStatus.PUBLISHED);
        course.setInstructor(instructor);
        course = courseRepository.save(course);

        lesson1 = saveLesson(course, "Lesson 1", 1);
        lesson2 = saveLesson(course, "Lesson 2", 2);

        Cohort cohort = new Cohort();
        cohort.setCourse(course);
        cohort.setName("Cohort 1");
        cohort.setStartDate(LocalDate.of(2027, 1, 1));
        cohort.setEndDate(LocalDate.of(2027, 3, 1));
        cohort.setCapacity(20);
        cohort.setStatus(CohortStatus.IN_PROGRESS);
        cohort = cohortRepository.save(cohort);

        enrollment = new Enrollment();
        enrollment.setStudent(student);
        enrollment.setCohort(cohort);
        enrollment.setStatus(EnrollmentStatus.ACTIVE);
        enrollment = enrollmentRepository.save(enrollment);
    }

    @AfterEach
    void cleanup() {
        lessonProgressRepository.deleteAll();
        enrollmentRepository.deleteAll();
        cohortRepository.deleteAll();
        lessonRepository.deleteAll();
        courseRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void concurrentAndRepeatedCompletionIsIdempotentAndUpdatesMyEnrollmentsProgress() throws Exception {
        int threads = 5;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<LessonProgressResponse>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            futures.add(executor.submit(() -> {
                ready.countDown();
                start.await();
                return lessonProgressService.completeLesson(enrollment.getId(), lesson1.getId(), student.getEmail());
            }));
        }

        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        start.countDown();

        List<Long> returnedIds = new ArrayList<>();
        for (Future<LessonProgressResponse> f : futures) {
            returnedIds.add(f.get(5, TimeUnit.SECONDS).id());
        }
        executor.shutdown();

        assertThat(returnedIds).hasSize(threads);
        assertThat(returnedIds.stream().distinct().count()).isEqualTo(1);
        assertThat(lessonProgressRepository.count()).isEqualTo(1);

        List<MyEnrollmentResponse> halfDone = enrollmentService.getMyEnrollments(student.getEmail());
        assertThat(halfDone).hasSize(1);
        assertThat(halfDone.get(0).progressPercentage()).isEqualTo(50);

        lessonProgressService.completeLesson(enrollment.getId(), lesson2.getId(), student.getEmail());
        List<MyEnrollmentResponse> allDone = enrollmentService.getMyEnrollments(student.getEmail());
        assertThat(allDone.get(0).progressPercentage()).isEqualTo(100);
    }

    private User saveUser(String name, String email, Role role) {
        User u = new User();
        u.setFullName(name);
        u.setEmail(email);
        u.setPassword("$2a$10$abcdefghijklmnopqrstuuMZ9w3yJ8f7O0lWqR0XyZ1abcdEfGhi");
        u.setRole(role);
        return userRepository.save(u);
    }

    private Lesson saveLesson(Course course, String title, int order) {
        Lesson l = new Lesson();
        l.setCourse(course);
        l.setTitle(title);
        l.setContent("Content");
        l.setOrderIndex(order);
        l.setDurationMinutes(30);
        return lessonRepository.save(l);
    }
}
