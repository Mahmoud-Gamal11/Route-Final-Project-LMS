package com.route.lms.course;

import com.route.lms.cohort.entity.Cohort;
import com.route.lms.cohort.entity.CohortStatus;
import com.route.lms.cohort.repository.CohortRepository;
import com.route.lms.config.CacheConfig;
import com.route.lms.course.dto.CourseDetailsResponse;
import com.route.lms.course.entity.Course;
import com.route.lms.course.entity.CourseLevel;
import com.route.lms.course.entity.CourseStatus;
import com.route.lms.course.repository.CourseRepository;
import com.route.lms.course.service.CourseService;
import com.route.lms.enrollment.entity.Enrollment;
import com.route.lms.enrollment.entity.EnrollmentStatus;
import com.route.lms.enrollment.repository.EnrollmentRepository;
import com.route.lms.lesson.dto.LessonResponse;
import com.route.lms.lesson.entity.Lesson;
import com.route.lms.lesson.repository.LessonRepository;
import com.route.lms.tag.entity.Tag;
import com.route.lms.tag.repository.TagRepository;
import com.route.lms.user.entity.Role;
import com.route.lms.user.entity.User;
import com.route.lms.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class LessonContentAccessIntegrationTest {

    @Autowired private CourseService courseService;
    @Autowired private CourseRepository courseRepository;
    @Autowired private LessonRepository lessonRepository;
    @Autowired private TagRepository tagRepository;
    @Autowired private CohortRepository cohortRepository;
    @Autowired private EnrollmentRepository enrollmentRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private CacheManager cacheManager;

    private Long courseId;
    private User admin;
    private User ownerInstructor;
    private User otherInstructor;
    private User activeStudent;
    private User passedStudent;
    private User failedStudent;
    private User withdrawnStudent;
    private User cancelledCohortStudent;
    private User unenrolledStudent;

    @BeforeEach
    void setUp() {
        clearCache();
        cleanDb();

        admin = saveUser("Admin", "admin-lc@route.com", Role.ADMIN);
        ownerInstructor = saveUser("Owner Instructor", "owner-lc@route.com", Role.INSTRUCTOR);
        otherInstructor = saveUser("Other Instructor", "other-lc@route.com", Role.INSTRUCTOR);
        activeStudent = saveUser("Active Student", "active-lc@route.com", Role.STUDENT);
        passedStudent = saveUser("Passed Student", "passed-lc@route.com", Role.STUDENT);
        failedStudent = saveUser("Failed Student", "failed-lc@route.com", Role.STUDENT);
        withdrawnStudent = saveUser("Withdrawn Student", "withdrawn-lc@route.com", Role.STUDENT);
        cancelledCohortStudent = saveUser("Cancelled Student", "cancelled-lc@route.com", Role.STUDENT);
        unenrolledStudent = saveUser("Unenrolled Student", "unenrolled-lc@route.com", Role.STUDENT);

        Tag javaTag = tagRepository.saveAndFlush(new Tag("java"));
        Course course = new Course();
        course.setTitle("Protected Content Course");
        course.setDescription("Public course overview");
        course.setLevel(CourseLevel.INTERMEDIATE);
        course.setStatus(CourseStatus.PUBLISHED);
        course.setInstructor(ownerInstructor);
        course.setTags(new HashSet<>(Set.of(javaTag)));
        course = courseRepository.saveAndFlush(course);
        courseId = course.getId();

        saveLesson(course, "Lesson 1", "Secret Lesson 1 Content", 1, 30);
        saveLesson(course, "Lesson 2", "Secret Lesson 2 Content", 2, 45);

        Cohort activeCohort = saveCohort(course, "Active Cohort", CohortStatus.IN_PROGRESS);
        Cohort completedCohort = saveCohort(course, "Completed Cohort", CohortStatus.COMPLETED);
        Cohort cancelledCohort = saveCohort(course, "Cancelled Cohort", CohortStatus.CANCELLED);

        saveEnrollment(activeStudent, activeCohort, EnrollmentStatus.ACTIVE);
        saveEnrollment(passedStudent, completedCohort, EnrollmentStatus.PASSED);
        saveEnrollment(failedStudent, completedCohort, EnrollmentStatus.FAILED);
        saveEnrollment(withdrawnStudent, activeCohort, EnrollmentStatus.WITHDRAWN);
        saveEnrollment(cancelledCohortStudent, cancelledCohort, EnrollmentStatus.ACTIVE);
    }

    @AfterEach
    void tearDown() {
        clearCache();
        cleanDb();
    }

    @Test
    void enrolledActiveStudentSeesLessonContent() {
        CourseDetailsResponse details = courseService.getCourseDetails(courseId, activeStudent.getEmail());
        assertFullContentVisible(details);
    }

    @Test
    void enrolledPassedStudentSeesLessonContent() {
        CourseDetailsResponse details = courseService.getCourseDetails(courseId, passedStudent.getEmail());
        assertFullContentVisible(details);
    }

    @Test
    void enrolledFailedStudentSeesLessonContent() {
        CourseDetailsResponse details = courseService.getCourseDetails(courseId, failedStudent.getEmail());
        assertFullContentVisible(details);
    }

    @Test
    void nonEnrolledStudentSeesMetadataOnlyWithNullLessonContent() {
        CourseDetailsResponse details = courseService.getCourseDetails(courseId, unenrolledStudent.getEmail());
        assertContentRedacted(details);
    }

    @Test
    void withdrawnOrCancelledCohortStudentSeesNullLessonContent() {
        assertContentRedacted(courseService.getCourseDetails(courseId, withdrawnStudent.getEmail()));
        assertContentRedacted(courseService.getCourseDetails(courseId, cancelledCohortStudent.getEmail()));
    }

    @Test
    void owningInstructorSeesLessonContent() {
        CourseDetailsResponse details = courseService.getCourseDetails(courseId, ownerInstructor.getEmail());
        assertFullContentVisible(details);
    }

    @Test
    void differentInstructorSeesNullLessonContent() {
        CourseDetailsResponse details = courseService.getCourseDetails(courseId, otherInstructor.getEmail());
        assertContentRedacted(details);
    }

    @Test
    void adminSeesLessonContent() {
        CourseDetailsResponse details = courseService.getCourseDetails(courseId, admin.getEmail());
        assertFullContentVisible(details);
    }

    @Test
    void cachePopulatedByAdminDoesNotLeakContentToNonEnrolledStudent() {
        CourseDetailsResponse adminView = courseService.getCourseDetails(courseId, admin.getEmail());
        assertFullContentVisible(adminView);

        CourseDetailsResponse studentView = courseService.getCourseDetails(courseId, unenrolledStudent.getEmail());
        assertContentRedacted(studentView);

        // Shared cache must still hold the full unredacted CourseDetailsResponse
        CourseDetailsResponse cached = getCachedCourse(courseId);
        assertFullContentVisible(cached);
    }

    @Test
    void cachePopulatedByNonEnrolledStudentDoesNotContaminateAdminView() {
        CourseDetailsResponse studentView = courseService.getCourseDetails(courseId, unenrolledStudent.getEmail());
        assertContentRedacted(studentView);

        CourseDetailsResponse adminView = courseService.getCourseDetails(courseId, admin.getEmail());
        assertFullContentVisible(adminView);

        CourseDetailsResponse cached = getCachedCourse(courseId);
        assertFullContentVisible(cached);
    }

    private void assertFullContentVisible(CourseDetailsResponse details) {
        assertThat(details.title()).isEqualTo("Protected Content Course");
        assertThat(details.tags()).containsExactly("java");
        assertThat(details.lessons()).hasSize(2);
        assertThat(details.lessons()).extracting(LessonResponse::title)
                .containsExactly("Lesson 1", "Lesson 2");
        assertThat(details.lessons()).extracting(LessonResponse::content)
                .containsExactly("Secret Lesson 1 Content", "Secret Lesson 2 Content");
    }

    private void assertContentRedacted(CourseDetailsResponse details) {
        assertThat(details.title()).isEqualTo("Protected Content Course");
        assertThat(details.tags()).containsExactly("java");
        assertThat(details.lessons()).hasSize(2);
        assertThat(details.lessons()).extracting(LessonResponse::title)
                .containsExactly("Lesson 1", "Lesson 2");
        assertThat(details.lessons()).extracting(LessonResponse::durationMinutes)
                .containsExactly(30, 45);
        assertThat(details.lessons()).extracting(LessonResponse::content)
                .containsExactly(null, null);
    }

    private CourseDetailsResponse getCachedCourse(Long id) {
        Cache cache = cacheManager.getCache(CacheConfig.COURSES_CACHE);
        assertThat(cache).isNotNull();
        CourseDetailsResponse cached = cache.get(id, CourseDetailsResponse.class);
        assertThat(cached).isNotNull();
        return cached;
    }

    private void clearCache() {
        Cache cache = cacheManager.getCache(CacheConfig.COURSES_CACHE);
        if (cache != null) {
            cache.clear();
        }
    }

    private void cleanDb() {
        enrollmentRepository.deleteAll();
        cohortRepository.deleteAll();
        lessonRepository.deleteAll();
        courseRepository.deleteAll();
        tagRepository.deleteAll();
        userRepository.deleteAll();
    }

    private User saveUser(String fullName, String email, Role role) {
        User u = new User();
        u.setFullName(fullName);
        u.setEmail(email);
        u.setPassword("$2a$10$abcdefghijklmnopqrstuuMZ9w3yJ8f7O0lWqR0XyZ1abcdEfGhi");
        u.setRole(role);
        return userRepository.saveAndFlush(u);
    }

    private void saveLesson(Course course, String title, String content, int orderIndex, int durationMinutes) {
        Lesson l = new Lesson();
        l.setCourse(course);
        l.setTitle(title);
        l.setContent(content);
        l.setOrderIndex(orderIndex);
        l.setDurationMinutes(durationMinutes);
        lessonRepository.saveAndFlush(l);
    }

    private Cohort saveCohort(Course course, String name, CohortStatus status) {
        Cohort ch = new Cohort();
        ch.setCourse(course);
        ch.setName(name);
        ch.setStartDate(LocalDate.of(2027, 1, 1));
        ch.setEndDate(LocalDate.of(2027, 6, 1));
        ch.setCapacity(30);
        ch.setStatus(status);
        return cohortRepository.saveAndFlush(ch);
    }

    private void saveEnrollment(User student, Cohort cohort, EnrollmentStatus status) {
        Enrollment e = new Enrollment();
        e.setStudent(student);
        e.setCohort(cohort);
        e.setStatus(status);
        enrollmentRepository.saveAndFlush(e);
    }
}
