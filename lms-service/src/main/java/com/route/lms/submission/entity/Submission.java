package com.route.lms.submission.entity;

import com.route.lms.assignment.entity.Assignment;
import com.route.lms.user.entity.User;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Objects;

@Entity
@Table(
        name = "submissions",
        uniqueConstraints = @UniqueConstraint(name = "uq_submissions_assign_student", columnNames = {"assignment_id", "student_id"})
)
@Getter
@Setter
@NoArgsConstructor
public class Submission {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "assignment_id", nullable = false)
    private Assignment assignment;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "student_id", nullable = false)
    private User student;

    @Lob
    @Column(name = "content", nullable = false)
    private String content;

    @Column(name = "submitted_at", nullable = false, updatable = false)
    private LocalDateTime submittedAt;

    @JdbcTypeCode(SqlTypes.BOOLEAN)
    @Column(name = "is_late", nullable = false)
    private Boolean late = false;

    @Column(name = "score", precision = 12, scale = 2)
    private BigDecimal score;

    @Column(name = "final_score", precision = 12, scale = 2)
    private BigDecimal finalScore;

    @Lob
    @Column(name = "feedback")
    private String feedback;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private SubmissionStatus status = SubmissionStatus.SUBMITTED;

    @PrePersist
    protected void onCreate() {
        if (this.submittedAt == null) {
            this.submittedAt = LocalDateTime.now();
        }
        if (this.late == null) {
            this.late = false;
        }
        if (this.status == null) {
            this.status = SubmissionStatus.SUBMITTED;
        }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Submission other)) return false;
        return id != null && Objects.equals(id, other.id);
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }

    @Override
    public String toString() {
        return "Submission{id=" + id + ", status=" + status + ", late=" + late + "}";
    }
}
