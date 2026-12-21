package com.route.lms.submission.repository;

import com.route.lms.submission.entity.Submission;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface SubmissionRepository extends JpaRepository<Submission, Long> {

    boolean existsByAssignmentIdAndStudentId(Long assignmentId, Long studentId);

    @EntityGraph(attributePaths = {
            "assignment",
            "assignment.cohort",
            "assignment.cohort.course",
            "assignment.cohort.course.instructor",
            "student"
    })
    @Query("SELECT s FROM Submission s WHERE s.id = :id")
    Optional<Submission> findByIdWithDetails(@Param("id") Long id);
}
