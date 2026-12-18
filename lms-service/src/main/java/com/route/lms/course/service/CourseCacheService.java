package com.route.lms.course.service;

import com.route.lms.common.exception.ResourceNotFoundException;
import com.route.lms.config.CacheConfig;
import com.route.lms.course.dto.CourseDetailsResponse;
import com.route.lms.course.entity.Course;
import com.route.lms.course.mapper.CourseMapper;
import com.route.lms.course.repository.CourseRepository;
import com.route.lms.lesson.entity.Lesson;
import com.route.lms.lesson.repository.LessonRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class CourseCacheService {

    private final CourseRepository courseRepository;
    private final LessonRepository lessonRepository;
    private final CourseMapper courseMapper;

    @Cacheable(value = CacheConfig.COURSES_CACHE, key = "#id")
    @Transactional(readOnly = true)
    public CourseDetailsResponse getCourseDetails(Long id) {
        Course course = courseRepository.findByIdWithInstructorAndTags(id)
                .orElseThrow(() -> new ResourceNotFoundException("Course not found"));
        List<Lesson> lessons = lessonRepository.findByCourseIdOrderByOrderIndexAsc(id);
        return courseMapper.toDetailsResponse(course, lessons);
    }

    @CacheEvict(value = CacheConfig.COURSES_CACHE, key = "#id")
    public void evictCourseDetails(Long id) {
        // Cache eviction handled by Spring Cache AOP
    }
}
