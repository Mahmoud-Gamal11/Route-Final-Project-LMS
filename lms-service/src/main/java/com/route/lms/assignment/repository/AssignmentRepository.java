package com.route.lms.assignment.repository;

import com.route.lms.assignment.entity.Assignment;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface AssignmentRepository extends JpaRepository<Assignment, Long> {

    @EntityGraph(attributePaths = {"cohort", "cohort.course", "cohort.course.instructor"})
    @Query("SELECT a FROM Assignment a WHERE a.id = :id")
    Optional<Assignment> findByIdWithCohortAndCourse(@Param("id") Long id);

    List<Assignment> findByCohortId(Long cohortId);
}
