package com.route.lms.config;

import com.route.lms.cohort.entity.Cohort;
import com.route.lms.cohort.entity.CohortStatus;
import com.route.lms.cohort.repository.CohortRepository;
import com.route.lms.course.entity.Course;
import com.route.lms.course.entity.CourseLevel;
import com.route.lms.course.entity.CourseStatus;
import com.route.lms.course.repository.CourseRepository;
import com.route.lms.lesson.entity.Lesson;
import com.route.lms.lesson.repository.LessonRepository;
import com.route.lms.tag.entity.Tag;
import com.route.lms.tag.repository.TagRepository;
import com.route.lms.user.entity.Role;
import com.route.lms.user.entity.User;
import com.route.lms.user.repository.UserRepository;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;

@Slf4j
@Component
@Profile("dev")
@RequiredArgsConstructor
public class DevDataSeeder {

    private static final String SEED_ADMIN_EMAIL = "admin@route.com";
    private static final String DEFAULT_DEV_PASSWORD = "RoutePass123";

    private final UserRepository userRepository;
    private final TagRepository tagRepository;
    private final CourseRepository courseRepository;
    private final LessonRepository lessonRepository;
    private final CohortRepository cohortRepository;
    private final PasswordEncoder passwordEncoder;
    private final TransactionTemplate transactionTemplate;

    @PostConstruct
    public void seedDevData() {
        transactionTemplate.executeWithoutResult(status -> {
            if (userRepository.existsByEmail(SEED_ADMIN_EMAIL)) {
                log.info("Dev seed data already exists; skipping seeding.");
                return;
            }

            String encodedPassword = passwordEncoder.encode(DEFAULT_DEV_PASSWORD);

            createUserIfAbsent("Route Admin", SEED_ADMIN_EMAIL, encodedPassword, "01000000001", Role.ADMIN);
            User instructor1 = createUserIfAbsent("Dr. Sara Ali", "instructor1@route.com", encodedPassword, "01000000002", Role.INSTRUCTOR);
            User instructor2 = createUserIfAbsent("Eng. Omar Hassan", "instructor2@route.com", encodedPassword, "01000000003", Role.INSTRUCTOR);

            for (int i = 1; i <= 5; i++) {
                createUserIfAbsent(
                        "Student " + i,
                        "student" + i + "@route.com",
                        encodedPassword,
                        "0100000001" + i,
                        Role.STUDENT
                );
            }

            Tag javaTag = getOrCreateTag("java");
            Tag springTag = getOrCreateTag("spring");
            Tag dbTag = getOrCreateTag("database");

            Course course1 = createCourseIfAbsent(
                    "Java 21 Fundamentals",
                    "Core Java 21 features, OOP, streams, and concurrency.",
                    CourseLevel.BEGINNER,
                    instructor1,
                    Set.of(javaTag)
            );
            Course course2 = createCourseIfAbsent(
                    "Spring Boot Microservices",
                    "Build production REST APIs with Spring Boot 3.4, Security, and JPA.",
                    CourseLevel.INTERMEDIATE,
                    instructor1,
                    Set.of(javaTag, springTag)
            );
            Course course3 = createCourseIfAbsent(
                    "Oracle SQL & Performance",
                    "Relational modeling, indexing, and query optimization for Oracle Database.",
                    CourseLevel.ADVANCED,
                    instructor2,
                    Set.of(dbTag)
            );

            ensureLessons(course1);
            ensureLessons(course2);
            ensureLessons(course3);

            if (cohortRepository.count() == 0) {
                Cohort cohort = new Cohort();
                cohort.setCourse(course1);
                cohort.setName("Java 21 - Feb 2027");
                cohort.setStartDate(LocalDate.of(2027, 2, 1));
                cohort.setEndDate(LocalDate.of(2027, 4, 1));
                cohort.setCapacity(30);
                cohort.setStatus(CohortStatus.OPEN);
                cohortRepository.save(cohort);
            }

            log.info("Seeded dev data: 1 admin, 2 instructors, 5 students, 3 courses (3 lessons each), 1 open cohort.");
        });
    }

    private User createUserIfAbsent(String fullName, String email, String encodedPassword, String phone, Role role) {
        return userRepository.findByEmail(email).orElseGet(() -> {
            User u = new User();
            u.setFullName(fullName);
            u.setEmail(email);
            u.setPassword(encodedPassword);
            u.setPhone(phone);
            u.setRole(role);
            return userRepository.save(u);
        });
    }

    private Tag getOrCreateTag(String name) {
        return tagRepository.findByNameIgnoreCase(name)
                .orElseGet(() -> tagRepository.save(new Tag(name)));
    }

    private Course createCourseIfAbsent(
            String title,
            String description,
            CourseLevel level,
            User instructor,
            Set<Tag> tags
    ) {
        Course course = new Course();
        course.setTitle(title);
        course.setDescription(description);
        course.setLevel(level);
        course.setStatus(CourseStatus.PUBLISHED);
        course.setInstructor(instructor);
        course.setTags(new HashSet<>(tags));
        return courseRepository.save(course);
    }

    private void ensureLessons(Course course) {
        if (lessonRepository.countByCourseId(course.getId()) > 0) {
            return;
        }
        for (int i = 1; i <= 3; i++) {
            Lesson lesson = new Lesson();
            lesson.setCourse(course);
            lesson.setTitle(course.getTitle() + " - Lesson " + i);
            lesson.setContent("Detailed lesson content " + i + " for " + course.getTitle());
            lesson.setOrderIndex(i);
            lesson.setDurationMinutes(30 + (i * 10));
            lessonRepository.save(lesson);
        }
    }
}
