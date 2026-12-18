package com.route.lms.course;

import com.route.lms.common.response.PagedResponse;
import com.route.lms.course.dto.CourseSummaryResponse;
import com.route.lms.course.entity.Course;
import com.route.lms.course.entity.CourseLevel;
import com.route.lms.course.entity.CourseStatus;
import com.route.lms.course.repository.CourseRepository;
import com.route.lms.course.service.CourseService;
import com.route.lms.lesson.repository.LessonRepository;
import com.route.lms.tag.entity.Tag;
import com.route.lms.tag.repository.TagRepository;
import com.route.lms.user.entity.Role;
import com.route.lms.user.entity.User;
import com.route.lms.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs real JPA Specification queries against the H2 test database. */
@SpringBootTest
@ActiveProfiles("test")
class CourseListingIntegrationTest {

    @Autowired private CourseService courseService;
    @Autowired private CourseRepository courseRepository;
    @Autowired private LessonRepository lessonRepository;
    @Autowired private TagRepository tagRepository;
    @Autowired private UserRepository userRepository;

    private Tag java;
    private Tag spring;
    private User instructor;

    @BeforeEach
    void seed() {
        lessonRepository.deleteAll();
        courseRepository.deleteAll();
        tagRepository.deleteAll();
        userRepository.deleteAll();

        instructor = new User();
        instructor.setFullName("Instructor");
        instructor.setEmail("inst@route.com");
        instructor.setPassword("x");
        instructor.setRole(Role.INSTRUCTOR);
        instructor = userRepository.save(instructor);
        java = tagRepository.save(new Tag("java"));
        spring = tagRepository.save(new Tag("spring"));

        LocalDateTime base = LocalDateTime.of(2026, 1, 1, 10, 0);
        save("Spring Boot Basics", CourseLevel.BEGINNER, CourseStatus.PUBLISHED, base.plusDays(1), java, spring);
        save("Advanced Spring", CourseLevel.ADVANCED, CourseStatus.PUBLISHED, base.plusDays(2), java, spring);
        save("Java Fundamentals", CourseLevel.BEGINNER, CourseStatus.PUBLISHED, base.plusDays(3), java);
        save("Oracle SQL", CourseLevel.INTERMEDIATE, CourseStatus.PUBLISHED, base.plusDays(4));
        save("Draft Spring Course", CourseLevel.BEGINNER, CourseStatus.DRAFT, base.plusDays(5), spring);
        save("Archived Spring Course", CourseLevel.BEGINNER, CourseStatus.ARCHIVED, base.plusDays(6), spring);
    }

    @org.junit.jupiter.api.AfterEach
    void cleanup() {
        lessonRepository.deleteAll();
        courseRepository.deleteAll();
        tagRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void onlyPublishedCoursesAreReturned() {
        PagedResponse<CourseSummaryResponse> res = list(null, null, null, 0, 10, null);
        assertThat(res.totalItems()).isEqualTo(4);
        assertThat(res.items()).allMatch(c -> c.status() == CourseStatus.PUBLISHED);
    }

    @Test
    void searchByTitleIsCaseInsensitive() {
        assertThat(titles(list("SPRING", null, null, 0, 10, "title")))
                .containsExactly("Advanced Spring", "Spring Boot Basics");
    }

    @Test
    void filterByLevel() {
        assertThat(titles(list(null, CourseLevel.BEGINNER, null, 0, 10, "title")))
                .containsExactly("Java Fundamentals", "Spring Boot Basics");
    }

    @Test
    void filterByTagReturnsNoDuplicates() {
        PagedResponse<CourseSummaryResponse> res = list(null, null, "JAVA", 0, 10, "title");
        assertThat(titles(res)).containsExactly("Advanced Spring", "Java Fundamentals", "Spring Boot Basics");
        assertThat(res.totalItems()).isEqualTo(3);
    }

    @Test
    void combinedFilters() {
        assertThat(titles(list("spring", CourseLevel.BEGINNER, "java", 0, 10, "title")))
                .containsExactly("Spring Boot Basics");
    }

    @Test
    void paginationAndPageMetadata() {
        PagedResponse<CourseSummaryResponse> page1 = list(null, null, null, 1, 3, "title");
        assertThat(page1.page()).isEqualTo(1);
        assertThat(page1.size()).isEqualTo(3);
        assertThat(page1.totalItems()).isEqualTo(4);
        assertThat(page1.totalPages()).isEqualTo(2);
        assertThat(titles(page1)).containsExactly("Spring Boot Basics");
    }

    @Test
    void defaultPageSizeIsTen() {
        assertThat(list(null, null, null, 0, 0, null).size()).isEqualTo(10);
    }

    @Test
    void pageSizeIsCappedAtFifty() {
        assertThat(list(null, null, null, 0, 500, null).size()).isEqualTo(50);
    }

    @Test
    void sortByTitleAscending() {
        assertThat(titles(list(null, null, null, 0, 10, "title")))
                .containsExactly("Advanced Spring", "Java Fundamentals", "Oracle SQL", "Spring Boot Basics");
    }

    @Test
    void sortByNewestFirstIsDefault() {
        assertThat(titles(list(null, null, null, 0, 10, "newest")))
                .containsExactly("Oracle SQL", "Java Fundamentals", "Advanced Spring", "Spring Boot Basics");
        assertThat(titles(list(null, null, null, 0, 10, null)))
                .containsExactly("Oracle SQL", "Java Fundamentals", "Advanced Spring", "Spring Boot Basics");
    }

    private PagedResponse<CourseSummaryResponse> list(String q, CourseLevel level, String tag, int page, int size, String sort) {
        return courseService.listPublishedCourses(q, level, tag, page, size, sort);
    }

    private static java.util.List<String> titles(PagedResponse<CourseSummaryResponse> res) {
        return res.items().stream().map(CourseSummaryResponse::title).toList();
    }

    private void save(String title, CourseLevel level, CourseStatus status, LocalDateTime createdAt, Tag... tags) {
        Course c = new Course();
        c.setTitle(title);
        c.setDescription("desc");
        c.setLevel(level);
        c.setStatus(status);
        c.setInstructor(instructor);
        c.setCreatedAt(createdAt);
        c.setUpdatedAt(createdAt);
        c.setTags(new HashSet<>(Set.of(tags)));
        courseRepository.save(c);
    }
}
