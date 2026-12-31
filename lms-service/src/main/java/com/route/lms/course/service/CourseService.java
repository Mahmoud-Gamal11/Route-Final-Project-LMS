package com.route.lms.course.service;

import com.route.lms.cohort.entity.CohortStatus;
import com.route.lms.common.exception.ConflictException;
import com.route.lms.common.exception.ResourceNotFoundException;
import com.route.lms.common.response.PagedResponse;
import com.route.lms.course.dto.CourseDetailsResponse;
import com.route.lms.course.dto.CourseResponse;
import com.route.lms.course.dto.CourseSummaryResponse;
import com.route.lms.course.dto.CreateCourseRequest;
import com.route.lms.course.dto.UpdateCourseRequest;
import com.route.lms.course.entity.Course;
import com.route.lms.course.entity.CourseLevel;
import com.route.lms.course.entity.CourseStatus;
import com.route.lms.course.mapper.CourseMapper;
import com.route.lms.course.repository.CourseRepository;
import com.route.lms.enrollment.entity.EnrollmentStatus;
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
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class CourseService {

    private static final int DEFAULT_PAGE_SIZE = 10;
    private static final int MAX_PAGE_SIZE = 50;
    private static final Set<EnrollmentStatus> LESSON_CONTENT_ELIGIBLE_STATUSES = Set.of(
            EnrollmentStatus.ACTIVE,
            EnrollmentStatus.PASSED,
            EnrollmentStatus.FAILED
    );

    private final CourseRepository courseRepository;
    private final LessonRepository lessonRepository;
    private final TagRepository tagRepository;
    private final UserRepository userRepository;
    private final EnrollmentRepository enrollmentRepository;
    private final CourseMapper courseMapper;
    private final CourseCacheService courseCacheService;

    @Transactional
    public CourseResponse createCourse(CreateCourseRequest request, String userEmail) {
        User currentUser = loadUserByEmail(userEmail);
        if (currentUser.getRole() != Role.INSTRUCTOR && currentUser.getRole() != Role.ADMIN) {
            throw new AccessDeniedException("Only instructors or admins can create courses");
        }

        String normalizedTitle = request.title().trim();
        if (courseRepository.existsByTitleIgnoreCase(normalizedTitle)) {
            throw new ConflictException("COURSE_TITLE_EXISTS", "Course title already exists");
        }

        Course course = new Course();
        course.setTitle(normalizedTitle);
        course.setDescription(request.description().trim());
        course.setLevel(request.level());
        course.setStatus(CourseStatus.DRAFT);
        course.setInstructor(currentUser);
        course.setTags(resolveTags(request.tags()));

        Course saved = courseRepository.save(course);
        log.info("Created course id={} by userId={}", saved.getId(), currentUser.getId());
        return courseMapper.toResponse(saved);
    }

    @Transactional
    public CourseResponse updateCourse(Long id, UpdateCourseRequest request, String userEmail) {
        Course course = findCourseOrThrow(id);
        User currentUser = loadUserByEmail(userEmail);
        verifyOwnershipOrAdmin(course, currentUser);

        if (course.getStatus() == CourseStatus.ARCHIVED) {
            throw new ConflictException("COURSE_ARCHIVED", "Archived courses cannot be updated");
        }

        String normalizedTitle = request.title().trim();
        if (courseRepository.existsByTitleIgnoreCaseAndIdNot(normalizedTitle, id)) {
            throw new ConflictException("COURSE_TITLE_EXISTS", "Course title already exists");
        }

        course.setTitle(normalizedTitle);
        course.setDescription(request.description().trim());
        course.setLevel(request.level());
        course.setTags(resolveTags(request.tags()));
        course.setUpdatedAt(LocalDateTime.now());

        Course saved = courseRepository.save(course);
        courseCacheService.evictCourseDetails(id);
        return courseMapper.toResponse(saved);
    }

    @Transactional
    public LessonResponse addLesson(Long courseId, CreateLessonRequest request, String userEmail) {
        Course course = findCourseOrThrow(courseId);
        User currentUser = loadUserByEmail(userEmail);
        verifyOwnershipOrAdmin(course, currentUser);

        if (lessonRepository.existsByCourseIdAndOrderIndex(courseId, request.orderIndex())) {
            throw new ConflictException(
                    "DUPLICATE_LESSON_ORDER",
                    "A lesson with orderIndex " + request.orderIndex() + " already exists in this course"
            );
        }

        Lesson lesson = new Lesson();
        lesson.setCourse(course);
        lesson.setTitle(request.title().trim());
        lesson.setContent(request.content().trim());
        lesson.setOrderIndex(request.orderIndex());
        lesson.setDurationMinutes(request.durationMinutes());

        Lesson saved = lessonRepository.save(lesson);
        courseCacheService.evictCourseDetails(courseId);
        return courseMapper.toLessonResponse(saved);
    }

    @Transactional
    public CourseResponse publishCourse(Long id, String userEmail) {
        Course course = findCourseOrThrow(id);
        User currentUser = loadUserByEmail(userEmail);
        verifyOwnershipOrAdmin(course, currentUser);

        if (course.getStatus() != CourseStatus.DRAFT) {
            throw new ConflictException("INVALID_COURSE_STATE", "Only DRAFT courses can be published");
        }

        if (lessonRepository.countByCourseId(id) == 0) {
            throw new ConflictException(
                    "COURSE_HAS_NO_LESSONS",
                    "Course must have at least one lesson before publishing"
            );
        }

        course.setStatus(CourseStatus.PUBLISHED);
        course.setUpdatedAt(LocalDateTime.now());

        Course saved = courseRepository.save(course);
        courseCacheService.evictCourseDetails(id);
        return courseMapper.toResponse(saved);
    }

    @Transactional
    public CourseResponse archiveCourse(Long id, String userEmail) {
        Course course = findCourseOrThrow(id);
        User currentUser = loadUserByEmail(userEmail);
        verifyOwnershipOrAdmin(course, currentUser);

        if (course.getStatus() != CourseStatus.PUBLISHED) {
            throw new ConflictException("INVALID_COURSE_STATE", "Only PUBLISHED courses can be archived");
        }

        course.setStatus(CourseStatus.ARCHIVED);
        course.setUpdatedAt(LocalDateTime.now());

        Course saved = courseRepository.save(course);
        courseCacheService.evictCourseDetails(id);
        return courseMapper.toResponse(saved);
    }

    @Transactional(readOnly = true)
    public PagedResponse<CourseSummaryResponse> listPublishedCourses(
            String q,
            CourseLevel level,
            String tag,
            int page,
            int size,
            String sort
    ) {
        int safePage = Math.max(page, 0);
        int safeSize = size <= 0 ? DEFAULT_PAGE_SIZE : Math.min(size, MAX_PAGE_SIZE);
        Sort sortSpec = "title".equalsIgnoreCase(sort)
                ? Sort.by(Sort.Direction.ASC, "title")
                : Sort.by(Sort.Direction.DESC, "createdAt");

        Pageable pageable = PageRequest.of(safePage, safeSize, sortSpec);
        Specification<Course> spec = buildPublishedSpecification(q, level, tag);

        Page<CourseSummaryResponse> results = courseRepository.findAll(spec, pageable)
                .map(courseMapper::toSummaryResponse);
        return PagedResponse.from(results);
    }

    @Transactional(readOnly = true)
    public CourseDetailsResponse getCourseDetails(Long id, String userEmail) {
        // Shared cache always stores the full, unredacted CourseDetailsResponse keyed by course ID.
        CourseDetailsResponse details = courseCacheService.getCourseDetails(id);
        User currentUser = loadUserByEmail(userEmail);

        boolean isAdminOrOwner = currentUser.getRole() == Role.ADMIN
                || details.instructorId().equals(currentUser.getId());

        if (details.status() != CourseStatus.PUBLISHED) {
            if (isAdminOrOwner) {
                return details;
            }
            throw new ResourceNotFoundException("Course not found");
        }

        if (isAdminOrOwner || hasEligibleEnrollmentForCourse(currentUser, id)) {
            return details;
        }
        return redactLessonContent(details);
    }

    private boolean hasEligibleEnrollmentForCourse(User user, Long courseId) {
        if (user.getRole() != Role.STUDENT) {
            return false;
        }
        return enrollmentRepository.existsByStudentIdAndCohortCourseIdAndStatusInAndCohortStatusNot(
                user.getId(),
                courseId,
                LESSON_CONTENT_ELIGIBLE_STATUSES,
                CohortStatus.CANCELLED
        );
    }

    private CourseDetailsResponse redactLessonContent(CourseDetailsResponse fullDetails) {
        List<LessonResponse> redactedLessons = fullDetails.lessons().stream()
                .map(l -> new LessonResponse(l.id(), l.title(), null, l.orderIndex(), l.durationMinutes()))
                .toList();
        return new CourseDetailsResponse(
                fullDetails.id(),
                fullDetails.title(),
                fullDetails.description(),
                fullDetails.level(),
                fullDetails.status(),
                fullDetails.instructorId(),
                fullDetails.instructorName(),
                fullDetails.tags(),
                redactedLessons,
                fullDetails.createdAt(),
                fullDetails.updatedAt()
        );
    }

    private Specification<Course> buildPublishedSpecification(String q, CourseLevel level, String tag) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("status"), CourseStatus.PUBLISHED));

            if (q != null && !q.isBlank()) {
                String escaped = q.trim().toLowerCase(Locale.ROOT)
                        .replace("\\", "\\\\")
                        .replace("%", "\\%")
                        .replace("_", "\\_");
                predicates.add(cb.like(cb.lower(root.get("title")), "%" + escaped + "%", '\\'));
            }
            if (level != null) {
                predicates.add(cb.equal(root.get("level"), level));
            }
            if (tag != null && !tag.isBlank()) {
                var sub = query.subquery(Long.class);
                var subCourse = sub.from(Course.class);
                Join<Course, Tag> tagJoin = subCourse.join("tags", JoinType.INNER);
                sub.select(cb.literal(1L))
                        .where(
                                cb.equal(subCourse.get("id"), root.get("id")),
                                cb.equal(cb.lower(tagJoin.get("name")), tag.trim().toLowerCase(Locale.ROOT))
                        );
                predicates.add(cb.exists(sub));
            }

            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private Set<Tag> resolveTags(List<String> tagNames) {
        Set<Tag> resolved = new LinkedHashSet<>();
        if (tagNames == null || tagNames.isEmpty()) {
            return resolved;
        }
        Set<String> seen = new LinkedHashSet<>();
        for (String rawName : tagNames) {
            if (rawName == null || rawName.isBlank()) {
                continue;
            }
            String normalized = rawName.trim().toLowerCase(Locale.ROOT);
            if (!seen.add(normalized)) {
                continue;
            }
            Tag tag = tagRepository.findByNameIgnoreCase(normalized)
                    .orElseGet(() -> tagRepository.save(new Tag(normalized)));
            resolved.add(tag);
        }
        return resolved;
    }

    private Course findCourseOrThrow(Long id) {
        return courseRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Course not found"));
    }

    private User loadUserByEmail(String email) {
        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        return userRepository.findByEmail(normalizedEmail)
                .orElseThrow(() -> new ResourceNotFoundException("Authenticated user not found"));
    }

    private void verifyOwnershipOrAdmin(Course course, User currentUser) {
        if (currentUser.getRole() == Role.ADMIN) {
            return;
        }
        if (!course.getInstructor().getId().equals(currentUser.getId())) {
            throw new AccessDeniedException("You do not have permission to modify this course");
        }
    }
}
