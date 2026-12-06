package com.ukti.education.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * One baseline assessment attempt by a student (identified by roll number within a class).
 * Attempts are append-only: every retake is a new row with the next {@code attemptNumber}.
 */
@Entity
@Table(name = "baseline_attempts",
        indexes = @Index(name = "idx_baseline_attempts_class_roll", columnList = "class_id, roll_number"),
        uniqueConstraints = @UniqueConstraint(name = "uq_baseline_attempts_class_roll_attempt",
                columnNames = {"class_id", "roll_number", "attempt_number"}))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BaselineAttempt {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "school_uuid", nullable = false)
    private UUID schoolUuid;

    @Column(name = "class_id", nullable = false)
    private UUID classId;

    @Column(name = "class_level", nullable = false, length = 40)
    private String classLevel;

    @Column(name = "roll_number", nullable = false, length = 100)
    private String rollNumber;

    /** Resolved from users (school_uuid + class_id + roll_number, user_type='student'); null if not found. */
    @Column(name = "student_user_id")
    private UUID studentUserId;

    @Column(name = "attempt_number", nullable = false)
    private Integer attemptNumber;

    @Column(name = "total_questions", nullable = false)
    private Integer totalQuestions;

    @Column(name = "correct_count", nullable = false)
    private Double correctCount;

    @Column(nullable = false)
    private Integer percent;

    @Column(nullable = false, length = 30)
    private String band;

    /** Serialized JSON object (per-domain scores). */
    @Column(name = "domain_scores_json", columnDefinition = "jsonb")
    @JdbcTypeCode(SqlTypes.JSON)
    private String domainScoresJson;

    /** Serialized JSON array (per-question answers). */
    @Column(name = "answers_json", columnDefinition = "jsonb")
    @JdbcTypeCode(SqlTypes.JSON)
    private String answersJson;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
    }
}
