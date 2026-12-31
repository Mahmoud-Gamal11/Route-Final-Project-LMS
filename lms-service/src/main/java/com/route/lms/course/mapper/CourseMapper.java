package com.route.lms.course.mapper;

import com.route.lms.course.dto.CourseDetailsResponse;
import com.route.lms.course.dto.CourseResponse;
import com.route.lms.course.dto.CourseSummaryResponse;
import com.route.lms.course.entity.Course;
import com.route.lms.lesson.dto.LessonResponse;
import com.route.lms.lesson.entity.Lesson;
import com.route.lms.tag.entity.Tag;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class CourseMapper {

    public CourseResponse toResponse(Course course) {
        return new CourseResponse(
                course.getId(),
                course.getTitle(),
                course.getDescription(),
                course.getLevel(),
                course.getStatus(),
                course.getInstructor().getId(),
                course.getInstructor().getFullName(),
                extractSortedTagNames(course),
                course.getCreatedAt(),
                course.getUpdatedAt()
        );
    }

    public CourseSummaryResponse toSummaryResponse(Course course) {
        return new CourseSummaryResponse(
                course.getId(),
                course.getTitle(),
                course.getDescription(),
                course.getLevel(),
                course.getStatus(),
                course.getInstructor().getFullName(),
                course.getCreatedAt()
        );
    }

    public CourseDetailsResponse toDetailsResponse(Course course, java.util.Collection<Lesson> lessons) {
        List<LessonResponse> lessonResponses = lessons.stream()
                .sorted(java.util.Comparator.comparing(Lesson::getOrderIndex))
                .map(this::toLessonResponse)
                .toList();

        return new CourseDetailsResponse(
                course.getId(),
                course.getTitle(),
                course.getDescription(),
                course.getLevel(),
                course.getStatus(),
                course.getInstructor().getId(),
                course.getInstructor().getFullName(),
                extractSortedTagNames(course),
                lessonResponses,
                course.getCreatedAt(),
                course.getUpdatedAt()
        );
    }

    public LessonResponse toLessonResponse(Lesson lesson) {
        return new LessonResponse(
                lesson.getId(),
                lesson.getTitle(),
                lesson.getContent(),
                lesson.getOrderIndex(),
                lesson.getDurationMinutes()
        );
    }

    private List<String> extractSortedTagNames(Course course) {
        return course.getTags().stream()
                .map(Tag::getName)
                .sorted()
                .toList();
    }
}
