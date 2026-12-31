package com.route.lms.course.service;

import com.route.lms.common.exception.ConflictException;
import com.route.lms.course.dto.CourseResponse;
import com.route.lms.course.dto.CreateCourseRequest;
import com.route.lms.course.dto.UpdateCourseRequest;
import com.route.lms.course.entity.Course;
import com.route.lms.course.entity.CourseLevel;
import com.route.lms.course.entity.CourseStatus;
import com.route.lms.course.mapper.CourseMapper;
import com.route.lms.course.repository.CourseRepository;
import com.route.lms.enrollment.repository.EnrollmentRepository;
import com.route.lms.lesson.dto.CreateLessonRequest;
import com.route.lms.lesson.dto.LessonResponse;
import com.route.lms.lesson.entity.Lesson;
import com.route.lms.lesson.repository.LessonRepository;
import com.route.lms.tag.entity.Tag;
import com.route.lms.tag.repository.TagRepository;
import com.route.lms.user.entity.Role;
import com.route.lms.user.entity.User;
import com.route.lms.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CourseServiceTest {

    @Mock private CourseRepository courseRepository;
    @Mock private LessonRepository lessonRepository;
    @Mock private TagRepository tagRepository;
    @Mock private UserRepository userRepository;
    @Mock private EnrollmentRepository enrollmentRepository;
    @Mock private CourseCacheService courseCacheService;

    private CourseService service;
    private User owner;
    private User otherInstructor;
    private User admin;

    @BeforeEach
    void setUp() {
        service = new CourseService(courseRepository, lessonRepository, tagRepository,
                userRepository, enrollmentRepository, new CourseMapper(), courseCacheService);
        owner = user(1L, "owner@route.com", Role.INSTRUCTOR);
        otherInstructor = user(2L, "other@route.com", Role.INSTRUCTOR);
        admin = user(3L, "admin@route.com", Role.ADMIN);
    }

    // ---------- create ----------

    @Test
    void createCourseStartsAsDraftOwnedByCurrentUserAndCreatesMissingTags() {
        stubUser(owner);
        Tag existing = tag(10L, "java");
        when(courseRepository.existsByTitleIgnoreCase("Spring Boot")).thenReturn(false);
        when(tagRepository.findByNameIgnoreCase("java")).thenReturn(Optional.of(existing));
        when(tagRepository.findByNameIgnoreCase("spring")).thenReturn(Optional.empty());
        when(tagRepository.save(any(Tag.class))).thenAnswer(i -> { Tag t = i.getArgument(0); t.setId(11L); return t; });
        when(courseRepository.save(any(Course.class))).thenAnswer(i -> { Course c = i.getArgument(0); c.setId(100L); return c; });

        CourseResponse res = service.createCourse(
                new CreateCourseRequest(" Spring Boot ", "Desc", CourseLevel.BEGINNER, List.of("Java", "spring", "JAVA")),
                "owner@route.com");

        assertThat(res.status()).isEqualTo(CourseStatus.DRAFT);
        assertThat(res.instructorId()).isEqualTo(1L);
        assertThat(res.title()).isEqualTo("Spring Boot");
        assertThat(res.tags()).containsExactly("java", "spring"); // existing reused, duplicate collapsed
        ArgumentCaptor<Tag> created = ArgumentCaptor.forClass(Tag.class);
        verify(tagRepository, times(1)).save(created.capture());
        assertThat(created.getValue().getName()).isEqualTo("spring");
    }

    @Test
    void createCourseWithOnlyExistingTagsCreatesNoNewTags() {
        stubUser(owner);
        when(tagRepository.findByNameIgnoreCase("java")).thenReturn(Optional.of(tag(10L, "java")));
        when(courseRepository.save(any(Course.class))).thenAnswer(i -> i.getArgument(0));

        CourseResponse res = service.createCourse(
                new CreateCourseRequest("Java Basics", "Desc", CourseLevel.BEGINNER, List.of("java")), "owner@route.com");

        assertThat(res.tags()).containsExactly("java");
        verify(tagRepository, never()).save(any());
    }

    @Test
    void createCourseWithDuplicateTitleReturnsConflict() {
        stubUser(owner);
        when(courseRepository.existsByTitleIgnoreCase("Java Basics")).thenReturn(true);

        assertThatThrownBy(() -> service.createCourse(
                new CreateCourseRequest("Java Basics", "Desc", CourseLevel.BEGINNER, null), "owner@route.com"))
                .isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("COURSE_TITLE_EXISTS");
        verify(courseRepository, never()).save(any());
    }

    @Test
    void studentCannotCreateCourseEvenIfRoleCheckIsBypassed() {
        stubUser(user(9L, "student@route.com", Role.STUDENT));
        assertThatThrownBy(() -> service.createCourse(
                new CreateCourseRequest("Java Basics", "Desc", CourseLevel.BEGINNER, null), "student@route.com"))
                .isInstanceOf(AccessDeniedException.class);
    }

    // ---------- update ----------

    @Test
    void ownerCanUpdateCourseAndCacheIsEvicted() {
        Course course = course(CourseStatus.DRAFT);
        stubCourse(course);
        stubUser(owner);
        when(courseRepository.save(any(Course.class))).thenAnswer(i -> i.getArgument(0));

        CourseResponse res = service.updateCourse(5L,
                new UpdateCourseRequest("New Title", "New desc", CourseLevel.ADVANCED, List.of()), "owner@route.com");

        assertThat(res.title()).isEqualTo("New Title");
        assertThat(res.level()).isEqualTo(CourseLevel.ADVANCED);
        assertThat(res.instructorId()).isEqualTo(1L); // instructor preserved
        assertThat(course.getUpdatedAt()).isNotNull();
        verify(courseCacheService).evictCourseDetails(5L);
    }

    @Test
    void adminCanUpdateAnyCourse() {
        stubCourse(course(CourseStatus.PUBLISHED));
        stubUser(admin);
        when(courseRepository.save(any(Course.class))).thenAnswer(i -> i.getArgument(0));

        CourseResponse res = service.updateCourse(5L,
                new UpdateCourseRequest("Admin Edit", "d", CourseLevel.BEGINNER, null), "admin@route.com");

        assertThat(res.title()).isEqualTo("Admin Edit");
        assertThat(res.instructorId()).isEqualTo(1L);
    }

    @Test
    void nonOwnerInstructorCannotUpdate() {
        Course course = course(CourseStatus.DRAFT);
        stubCourse(course);
        stubUser(otherInstructor);

        assertThatThrownBy(() -> service.updateCourse(5L,
                new UpdateCourseRequest("Hijack", "d", CourseLevel.BEGINNER, null), "other@route.com"))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(course.getTitle()).isEqualTo("Original");
        verify(courseRepository, never()).save(any());
    }

    @Test
    void archivedCourseCannotBeUpdated() {
        stubCourse(course(CourseStatus.ARCHIVED));
        stubUser(owner);

        assertThatThrownBy(() -> service.updateCourse(5L,
                new UpdateCourseRequest("x y z", "d", CourseLevel.BEGINNER, null), "owner@route.com"))
                .isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("COURSE_ARCHIVED");
    }

    // ---------- lessons ----------

    @Test
    void addLessonAssociatesWithCourseAndEvictsCache() {
        Course course = course(CourseStatus.DRAFT);
        stubCourse(course);
        stubUser(owner);
        when(lessonRepository.existsByCourseIdAndOrderIndex(5L, 1)).thenReturn(false);
        when(lessonRepository.save(any(Lesson.class))).thenAnswer(i -> { Lesson l = i.getArgument(0); l.setId(50L); return l; });

        LessonResponse res = service.addLesson(5L, new CreateLessonRequest("Intro", "Body", 1, 30), "owner@route.com");

        ArgumentCaptor<Lesson> saved = ArgumentCaptor.forClass(Lesson.class);
        verify(lessonRepository).save(saved.capture());
        assertThat(saved.getValue().getCourse()).isSameAs(course);
        assertThat(res.orderIndex()).isEqualTo(1);
        verify(courseCacheService).evictCourseDetails(5L);
    }

    @Test
    void duplicateLessonOrderIndexReturnsConflict() {
        stubCourse(course(CourseStatus.DRAFT));
        stubUser(owner);
        when(lessonRepository.existsByCourseIdAndOrderIndex(5L, 1)).thenReturn(true);

        assertThatThrownBy(() -> service.addLesson(5L, new CreateLessonRequest("Intro", "Body", 1, 30), "owner@route.com"))
                .isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("DUPLICATE_LESSON_ORDER");
        verify(lessonRepository, never()).save(any());
        verify(courseCacheService, never()).evictCourseDetails(anyLong());
    }

    // ---------- publish / archive ----------

    @Test
    void publishDraftCourseWithLessons() {
        Course course = course(CourseStatus.DRAFT);
        stubCourse(course);
        stubUser(owner);
        when(lessonRepository.countByCourseId(5L)).thenReturn(2L);
        when(courseRepository.save(any(Course.class))).thenAnswer(i -> i.getArgument(0));

        assertThat(service.publishCourse(5L, "owner@route.com").status()).isEqualTo(CourseStatus.PUBLISHED);
        verify(courseCacheService).evictCourseDetails(5L);
    }

    @Test
    void publishCourseWithoutLessonsReturnsConflict() {
        Course course = course(CourseStatus.DRAFT);
        stubCourse(course);
        stubUser(owner);
        when(lessonRepository.countByCourseId(5L)).thenReturn(0L);

        assertThatThrownBy(() -> service.publishCourse(5L, "owner@route.com"))
                .isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("COURSE_HAS_NO_LESSONS");
        assertThat(course.getStatus()).isEqualTo(CourseStatus.DRAFT);
    }

    @Test
    void publishNonDraftCourseReturnsConflict() {
        stubCourse(course(CourseStatus.PUBLISHED));
        stubUser(owner);
        assertThatThrownBy(() -> service.publishCourse(5L, "owner@route.com"))
                .isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("INVALID_COURSE_STATE");
    }

    @Test
    void archivePublishedCourse() {
        stubCourse(course(CourseStatus.PUBLISHED));
        stubUser(admin);
        when(courseRepository.save(any(Course.class))).thenAnswer(i -> i.getArgument(0));

        assertThat(service.archiveCourse(5L, "admin@route.com").status()).isEqualTo(CourseStatus.ARCHIVED);
        verify(courseCacheService).evictCourseDetails(5L);
    }

    @Test
    void archiveNonPublishedCourseReturnsConflict() {
        Course course = course(CourseStatus.DRAFT);
        stubCourse(course);
        stubUser(owner);
        assertThatThrownBy(() -> service.archiveCourse(5L, "owner@route.com"))
                .isInstanceOf(ConflictException.class);
        assertThat(course.getStatus()).isEqualTo(CourseStatus.DRAFT);
    }

    // ---------- helpers ----------

    private void stubUser(User u) {
        when(userRepository.findByEmail(u.getEmail())).thenReturn(Optional.of(u));
    }

    private void stubCourse(Course c) {
        when(courseRepository.findById(5L)).thenReturn(Optional.of(c));
    }

    private Course course(CourseStatus status) {
        Course c = new Course();
        c.setId(5L);
        c.setTitle("Original");
        c.setDescription("Desc");
        c.setLevel(CourseLevel.BEGINNER);
        c.setStatus(status);
        c.setInstructor(owner);
        return c;
    }

    private static User user(Long id, String email, Role role) {
        User u = new User();
        u.setId(id);
        u.setEmail(email);
        u.setFullName("User " + id);
        u.setRole(role);
        return u;
    }

    private static Tag tag(Long id, String name) {
        Tag t = new Tag(name);
        t.setId(id);
        return t;
    }
}
