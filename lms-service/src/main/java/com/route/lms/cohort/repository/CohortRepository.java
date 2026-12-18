package com.route.lms.cohort.repository;

import com.route.lms.cohort.entity.Cohort;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface CohortRepository extends JpaRepository<Cohort, Long> {

    @EntityGraph(attributePaths = {"course", "course.instructor"})
    @Query("SELECT c FROM Cohort c WHERE c.id = :id")
    Optional<Cohort> findByIdWithCourseAndInstructor(@Param("id") Long id);
}
