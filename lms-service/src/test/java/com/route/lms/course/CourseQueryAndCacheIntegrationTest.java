package com.route.lms.course;

import com.route.lms.course.dto.CourseDetailsResponse;
import com.route.lms.course.dto.UpdateCourseRequest;
import com.route.lms.course.entity.Course;
import com.route.lms.course.entity.CourseLevel;
import com.route.lms.course.entity.CourseStatus;
import com.route.lms.course.repository.CourseRepository;
import com.route.lms.course.service.CourseCacheService;
import com.route.lms.course.service.CourseService;
import com.route.lms.lesson.dto.CreateLessonRequest;
import com.route.lms.lesson.entity.Lesson;
import com.route.lms.lesson.repository.LessonRepository;
import com.route.lms.tag.entity.Tag;
import com.route.lms.tag.repository.TagRepository;
import com.route.lms.user.entity.Role;
import com.route.lms.user.entity.User;
import com.route.lms.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Measures real SQL statement counts (Hibernate statistics, H2 test DB) for the naive
 * vs. optimized course loading, and verifies the "courses" cache hit/eviction behavior.
 */
@SpringBootTest(properties = "logging.level.org.hibernate.SQL=DEBUG")
@ActiveProfiles("test")
class CourseQueryAndCacheIntegrationTest {

    @Autowired private CourseService courseService;
    @Autowired private CourseCacheService courseCacheService;
    @Autowired private CourseRepository courseRepository;
    @Autowired private LessonRepository lessonRepository;
    @Autowired private TagRepository tagRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private EntityManager entityManager;
    @Autowired private EntityManagerFactory emf;
    @Autowired private TransactionTemplate tx;
    @Autowired private CacheManager cacheManager;

    private Statistics stats;
    private Long courseId;
    private String ownerEmail;

    @BeforeEach
    void seed() {
        cacheManager.getCache("courses").clear();
        lessonRepository.deleteAll();
        courseRepository.deleteAll();
        tagRepository.deleteAll();
        userRepository.deleteAll();

        stats = emf.unwrap(SessionFactory.class).getStatistics();
        Tag java = tagRepository.save(new Tag("java"));
        Tag spring = tagRepository.save(new Tag("spring"));
        Tag db = tagRepository.save(new Tag("database"));

        for (int i = 1; i <= 3; i++) {
            User instructor = user("Instructor " + i, "inst" + i + "@route.com", Role.INSTRUCTOR);
            Course c = new Course();
            c.setTitle("Course " + i);
            c.setDescription("Description " + i);
            c.setLevel(CourseLevel.BEGINNER);
            c.setStatus(CourseStatus.PUBLISHED);
            c.setInstructor(instructor);
            c.setTags(new java.util.HashSet<>(Set.of(java, spring, db)));
            c = courseRepository.save(c);
            for (int l = 1; l <= 3; l++) {
                Lesson lesson = new Lesson();
                lesson.setCourse(c);
                lesson.setTitle("Lesson " + l);
                lesson.setContent("Content " + l);
                lesson.setOrderIndex(4 - l); // inserted out of order on purpose
                lesson.setDurationMinutes(30);
                lessonRepository.save(lesson);
            }
            if (i == 1) {
                courseId = c.getId();
                ownerEmail = instructor.getEmail();
            }
        }
    }

    @org.junit.jupiter.api.AfterEach
    void cleanup() {
        lessonRepository.deleteAll();
        courseRepository.deleteAll();
        tagRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void naiveDetailsLoadingIssuesExtraQueriesPerAssociation() {
        long count = countStatements("NAIVE course details", () -> {
            Course c = courseRepository.findById(courseId).orElseThrow();
            c.getInstructor().getFullName();          // +1 query (lazy to-one)
            c.getTags().forEach(Tag::getName);        // +1 query (lazy many-to-many)
            c.getLessons().forEach(Lesson::getTitle); // +1 query (lazy one-to-many)
        });
        assertThat(count).isEqualTo(4);
    }

    @Test
    void optimizedDetailsLoadingUsesFetchJoinWithoutCartesianProduct() {
        long count = countStatements("OPTIMIZED course details", () -> {
            Course c = courseRepository.findByIdWithInstructorAndTags(courseId).orElseThrow();
            List<Lesson> lessons = lessonRepository.findByCourseIdOrderByOrderIndexAsc(courseId);
            c.getInstructor().getFullName();
            c.getTags().forEach(Tag::getName);
            assertThat(lessons).extracting(Lesson::getOrderIndex).containsExactly(1, 2, 3);
        });
        // 1 fetch-join (course + instructor + tags) + 1 for ordered lessons.
        assertThat(count).isEqualTo(2);
    }

    @Test
    void naiveListingIssuesOneInstructorQueryPerCourse() {
        long count = countStatements("NAIVE listing", () ->
                entityManager.createQuery("select c from Course c", Course.class).getResultList()
                        .forEach(c -> c.getInstructor().getFullName()));
        assertThat(count).isEqualTo(1 + 3); // classic N+1
    }

    @Test
    void optimizedListingUsesEntityGraphForInstructor() {
        long count = countStatements("OPTIMIZED listing", () ->
                courseRepository.findAll((Specification<Course>) (r, q, cb) -> cb.conjunction(), PageRequest.of(0, 10))
                        .forEach(c -> c.getInstructor().getFullName()));
        assertThat(count).isEqualTo(1); // single page fits, no count query needed
    }

    @Test
    void secondDetailsCallIsServedFromCacheWithNoSql() {
        CourseDetailsResponse first = courseCacheService.getCourseDetails(courseId);
        stats.clear();
        CourseDetailsResponse second = courseCacheService.getCourseDetails(courseId);

        assertThat(stats.getPrepareStatementCount()).isZero();
        assertThat(second).isEqualTo(first);
        assertThat(cacheManager.getCache("courses").get(courseId)).isNotNull();
    }

    @Test
    void updateEvictsCacheAndNextReadReturnsFreshData() {
        courseService.getCourseDetails(courseId, ownerEmail);
        assertThat(cacheManager.getCache("courses").get(courseId)).isNotNull();

        courseService.updateCourse(courseId,
                new UpdateCourseRequest("Course 1 Renamed", "New description", CourseLevel.ADVANCED, List.of("java")),
                ownerEmail);

        assertThat(cacheManager.getCache("courses").get(courseId)).isNull();
        CourseDetailsResponse fresh = courseService.getCourseDetails(courseId, ownerEmail);
        assertThat(fresh.title()).isEqualTo("Course 1 Renamed");
        assertThat(fresh.level()).isEqualTo(CourseLevel.ADVANCED);
        assertThat(fresh.tags()).containsExactly("java");
    }

    @Test
    void addingLessonEvictsCacheAndNextReadIncludesIt() {
        courseService.getCourseDetails(courseId, ownerEmail);

        courseService.addLesson(courseId, new CreateLessonRequest("Lesson 4", "Content 4", 4, 20), ownerEmail);

        assertThat(cacheManager.getCache("courses").get(courseId)).isNull();
        CourseDetailsResponse fresh = courseService.getCourseDetails(courseId, ownerEmail);
        assertThat(fresh.lessons()).extracting("orderIndex").containsExactly(1, 2, 3, 4);
    }

    private long countStatements(String label, Runnable work) {
        return tx.execute(status -> {
            entityManager.clear();
            stats.clear();
            System.out.println("===== BEGIN " + label + " =====");
            work.run();
            System.out.println("===== END " + label + " =====");
            return stats.getPrepareStatementCount();
        });
    }

    private User user(String name, String email, Role role) {
        User u = new User();
        u.setFullName(name);
        u.setEmail(email);
        u.setPassword("$2a$10$abcdefghijklmnopqrstuuMZ9w3yJ8f7O0lWqR0XyZ1abcdEfGhi");
        u.setRole(role);
        return userRepository.save(u);
    }
}
