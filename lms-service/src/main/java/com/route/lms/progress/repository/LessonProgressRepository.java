package com.route.lms.progress.repository;

import com.route.lms.progress.entity.LessonProgress;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface LessonProgressRepository extends JpaRepository<LessonProgress, Long> {

    Optional<LessonProgress> findByEnrollmentIdAndLessonId(Long enrollmentId, Long lessonId);

    @Query("SELECT lp.enrollment.id, COUNT(lp.id) FROM LessonProgress lp " +
            "WHERE lp.enrollment.id IN :enrollmentIds GROUP BY lp.enrollment.id")
    List<Object[]> countCompletedByEnrollmentIds(@Param("enrollmentIds") Collection<Long> enrollmentIds);
}
