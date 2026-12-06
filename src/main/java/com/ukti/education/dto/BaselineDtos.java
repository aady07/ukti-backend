package com.ukti.education.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Builder;
import lombok.Data;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Baseline assessment attempts.
 * JSON blobs (domainScores / answers) are typed as Map / List / Object rather than Jackson 2 {@code JsonNode}:
 * Spring Boot 4 uses Jackson 3 for HTTP bodies, which cannot reliably (de)serialize Jackson 2 nodes.
 */
public final class BaselineDtos {

    private BaselineDtos() {}

    /** POST /schools/{schoolId}/classes/{classId}/baseline/attempts */
    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class CreateAttemptRequest {
        private String rollNumber;
        private String classLevel;
        private Instant startedAt;
        private Instant completedAt;
        private Integer totalQuestions;
        private Double correctCount;
        private Integer percent;
        private String band;
        private Map<String, Object> domainScores;
        private List<Object> answers;
    }

    /** Attempt without answers (used in class summary). */
    @Data
    @Builder
    public static class AttemptSummary {
        private UUID id;
        private Integer attemptNumber;
        private Integer percent;
        private String band;
        private Double correctCount;
        private Integer totalQuestions;
        private Instant completedAt;
        private Object domainScores;
    }

    /** Full attempt (AttemptSummary fields + classLevel, startedAt, createdAt, answers). */
    @Data
    @Builder
    public static class Attempt {
        private UUID id;
        private Integer attemptNumber;
        private Integer percent;
        private String band;
        private Double correctCount;
        private Integer totalQuestions;
        private Instant completedAt;
        private Object domainScores;
        private String classLevel;
        private Instant startedAt;
        private Instant createdAt;
        private Object answers;
    }

    @Data
    @Builder
    public static class RollSummary {
        private String rollNumber;
        private String studentName;
        private int attemptCount;
        private AttemptSummary first;
        private AttemptSummary latest;
    }

    /** GET /schools/{schoolId}/classes/{classId}/baseline/summary */
    @Data
    @Builder
    public static class ClassSummaryResponse {
        private UUID classId;
        private List<RollSummary> rolls;
    }

    /** GET /schools/{schoolId}/classes/{classId}/baseline/rolls/{rollNumber}/attempts */
    @Data
    @Builder
    public static class RollAttemptsResponse {
        private String rollNumber;
        private List<Attempt> attempts;
    }
}
