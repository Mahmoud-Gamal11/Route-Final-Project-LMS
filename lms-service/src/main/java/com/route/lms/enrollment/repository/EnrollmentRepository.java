package com.route.lms.enrollment.repository;

import com.route.lms.cohort.entity.CohortStatus;
import com.route.lms.enrollment.entity.Enrollment;
import com.route.lms.enrollment.entity.EnrollmentStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface EnrollmentRepository extends JpaRepository<Enrollment, Long> {

    Optional<Enrollment> findByStudentIdAndCohortId(Long studentId, Long cohortId);

    boolean existsByStudentIdAndCohortId(Long studentId, Long cohortId);

    boolean existsByStudentIdAndCohortIdAndStatus(Long studentId, Long cohortId, EnrollmentStatus status);

    boolean existsByStudentIdAndCohortCourseIdAndStatus(Long studentId, Long courseId, EnrollmentStatus status);

    boolean existsByStudentIdAndCohortCourseIdAndStatusInAndCohortStatusNot(
            Long studentId,
            Long courseId,
            Collection<EnrollmentStatus> statuses,
            CohortStatus excludedCohortStatus
    );

    long countByCohortIdAndStatus(Long cohortId, EnrollmentStatus status);

    @EntityGraph(attributePaths = {"cohort", "cohort.course"})
    @Query("SELECT e FROM Enrollment e WHERE e.student.id = :studentId ORDER BY e.enrolledAt DESC")
    List<Enrollment> findByStudentIdWithCohortAndCourseOrderByEnrolledAtDesc(@Param("studentId") Long studentId);

    @EntityGraph(attributePaths = {"student"})
    @Query("SELECT e FROM Enrollment e WHERE e.cohort.id = :cohortId ORDER BY e.enrolledAt DESC")
    Page<Enrollment> findByCohortIdWithStudent(@Param("cohortId") Long cohortId, Pageable pageable);

    @EntityGraph(attributePaths = {"student", "cohort"})
    @Query("SELECT e FROM Enrollment e WHERE e.id = :id")
    Optional<Enrollment> findByIdWithStudentAndCohort(@Param("id") Long id);

    @EntityGraph(attributePaths = {"student", "cohort", "cohort.course"})
    @Query("SELECT e FROM Enrollment e WHERE e.id = :id")
    Optional<Enrollment> findByIdWithStudentAndCohortAndCourse(@Param("id") Long id);

    @EntityGraph(attributePaths = {"student"})
    @Query("SELECT e FROM Enrollment e WHERE e.cohort.id = :cohortId AND e.status = :status")
    List<Enrollment> findByCohortIdAndStatusWithStudent(
            @Param("cohortId") Long cohortId,
            @Param("status") EnrollmentStatus status);

    @EntityGraph(attributePaths = {"student"})
    @Query("SELECT e FROM Enrollment e WHERE e.cohort.id = :cohortId AND e.finalGrade IS NOT NULL")
    List<Enrollment> findByCohortIdWithFinalGradeAndStudent(@Param("cohortId") Long cohortId);
}
