package com.route.lms.lesson.repository;

import com.route.lms.lesson.entity.Lesson;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface LessonRepository extends JpaRepository<Lesson, Long> {

    boolean existsByCourseIdAndOrderIndex(Long courseId, Integer orderIndex);

    long countByCourseId(Long courseId);

    List<Lesson> findByCourseIdOrderByOrderIndexAsc(Long courseId);

    @Query("SELECT l.course.id, COUNT(l.id) FROM Lesson l " +
            "WHERE l.course.id IN :courseIds GROUP BY l.course.id")
    List<Object[]> countByCourseIds(@Param("courseIds") Collection<Long> courseIds);
}
