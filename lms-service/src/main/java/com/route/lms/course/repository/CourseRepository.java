package com.route.lms.course.repository;

import com.route.lms.course.entity.Course;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface CourseRepository extends JpaRepository<Course, Long>, JpaSpecificationExecutor<Course> {

    /** Listing: fetch the to-one instructor eagerly (pagination-safe) to avoid one query per course. */
    @Override
    @EntityGraph(attributePaths = "instructor")
    Page<Course> findAll(Specification<Course> spec, Pageable pageable);

    boolean existsByTitleIgnoreCase(String title);

    boolean existsByTitleIgnoreCaseAndIdNot(String title, Long id);

    @Query("SELECT c FROM Course c JOIN FETCH c.instructor LEFT JOIN FETCH c.tags WHERE c.id = :id")
    Optional<Course> findByIdWithInstructorAndTags(@Param("id") Long id);

    @Query("SELECT c FROM Course c JOIN FETCH c.instructor LEFT JOIN FETCH c.tags LEFT JOIN FETCH c.lessons WHERE c.id = :id")
    Optional<Course> findByIdWithDetails(@Param("id") Long id);
}
