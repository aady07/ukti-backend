package com.ukti.education.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ukti.education.dto.BaselineDtos;
import com.ukti.education.entity.BaselineAttempt;
import com.ukti.education.entity.User;
import com.ukti.education.repository.BaselineAttemptRepository;
import com.ukti.education.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class BaselineAttemptService {

    private static final String STUDENT = "student";

    /** Spring Boot 4 does not always register an {@code ObjectMapper} bean; local mapper for JSONB blobs. */
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();

    private final BaselineAttemptRepository baselineAttemptRepository;
    private final UserRepository userRepository;

    /**
     * Appends a new attempt (never overwrites). attemptNumber = max existing for (classId, rollNumber) + 1.
     * A concurrent insert for the same roll surfaces as DataIntegrityViolationException (unique constraint);
     * callers may retry.
     *
     * @throws IllegalArgumentException on invalid input
     */
    @Transactional
    public BaselineDtos.Attempt createAttempt(UUID schoolId, UUID classId, BaselineDtos.CreateAttemptRequest req) {
        if (req == null) throw new IllegalArgumentException("Request body is required");
        String roll = trimToNull(req.getRollNumber());
        if (roll == null) throw new IllegalArgumentException("rollNumber is required");
        if (roll.length() > 100) throw new IllegalArgumentException("rollNumber must be at most 100 characters");
        String classLevel = trimToNull(req.getClassLevel());
        if (classLevel == null) throw new IllegalArgumentException("classLevel is required");
        if (classLevel.length() > 40) throw new IllegalArgumentException("classLevel must be at most 40 characters");
        String band = trimToNull(req.getBand());
        if (band == null) throw new IllegalArgumentException("band is required");
        if (band.length() > 30) throw new IllegalArgumentException("band must be at most 30 characters");
        if (req.getTotalQuestions() == null || req.getTotalQuestions() < 0) {
            throw new IllegalArgumentException("totalQuestions must be >= 0");
        }
        if (req.getCorrectCount() == null || req.getCorrectCount().isNaN() || req.getCorrectCount().isInfinite()) {
            throw new IllegalArgumentException("correctCount is required");
        }
        if (req.getPercent() == null) throw new IllegalArgumentException("percent is required");
        int percent = Math.max(0, Math.min(100, req.getPercent()));

        UUID studentUserId = userRepository
                .findBySchoolUuidAndClassIdAndRollNumberAndUserType(schoolId, classId, roll, STUDENT)
                .map(User::getId)
                .orElse(null);

        int attemptNumber = baselineAttemptRepository.findMaxAttemptNumber(classId, roll) + 1;

        BaselineAttempt attempt = BaselineAttempt.builder()
                .schoolUuid(schoolId)
                .classId(classId)
                .classLevel(classLevel)
                .rollNumber(roll)
                .studentUserId(studentUserId)
                .attemptNumber(attemptNumber)
                .totalQuestions(req.getTotalQuestions())
                .correctCount(req.getCorrectCount())
                .percent(percent)
                .band(band)
                .domainScoresJson(toJson(req.getDomainScores()))
                .answersJson(toJson(req.getAnswers()))
                .startedAt(req.getStartedAt())
                .completedAt(req.getCompletedAt())
                .build();
        attempt = baselineAttemptRepository.saveAndFlush(attempt);
        return toAttempt(attempt);
    }

    @Transactional(readOnly = true)
    public BaselineDtos.ClassSummaryResponse getClassSummary(UUID schoolId, UUID classId) {
        List<BaselineAttempt> all = baselineAttemptRepository.findByClassIdOrderByRollNumberAscAttemptNumberAsc(classId);

        // Group by roll, preserving attemptNumber ordering within each roll.
        Map<String, List<BaselineAttempt>> byRoll = new LinkedHashMap<>();
        for (BaselineAttempt a : all) {
            byRoll.computeIfAbsent(a.getRollNumber(), k -> new ArrayList<>()).add(a);
        }

        // Student names: by user id when resolved on the attempt, else by current roll in this class.
        Set<UUID> userIds = all.stream().map(BaselineAttempt::getStudentUserId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<UUID, String> nameById = new HashMap<>();
        if (!userIds.isEmpty()) {
            for (User u : userRepository.findAllById(userIds)) {
                nameById.put(u.getId(), u.getDisplayName());
            }
        }
        Map<String, String> nameByRoll = new HashMap<>();
        for (User u : userRepository.findBySchoolUuidAndClassIdAndUserType(schoolId, classId, STUDENT)) {
            if (u.getRollNumber() != null) nameByRoll.put(u.getRollNumber(), u.getDisplayName());
        }

        List<BaselineDtos.RollSummary> rolls = new ArrayList<>();
        for (Map.Entry<String, List<BaselineAttempt>> e : byRoll.entrySet()) {
            List<BaselineAttempt> attempts = e.getValue();
            BaselineAttempt first = attempts.get(0);
            BaselineAttempt latest = attempts.get(attempts.size() - 1);
            String name = null;
            for (int i = attempts.size() - 1; i >= 0 && name == null; i--) {
                UUID uid = attempts.get(i).getStudentUserId();
                if (uid != null) name = nameById.get(uid);
            }
            if (name == null) name = nameByRoll.get(e.getKey());
            rolls.add(BaselineDtos.RollSummary.builder()
                    .rollNumber(e.getKey())
                    .studentName(name)
                    .attemptCount(attempts.size())
                    .first(toSummary(first))
                    .latest(toSummary(latest))
                    .build());
        }
        rolls.sort((a, b) -> compareRolls(a.getRollNumber(), b.getRollNumber()));

        return BaselineDtos.ClassSummaryResponse.builder()
                .classId(classId)
                .rolls(rolls)
                .build();
    }

    @Transactional(readOnly = true)
    public BaselineDtos.RollAttemptsResponse getRollAttempts(UUID classId, String rollNumber) {
        String roll = rollNumber == null ? "" : rollNumber.trim();
        List<BaselineDtos.Attempt> attempts = baselineAttemptRepository
                .findByClassIdAndRollNumberOrderByAttemptNumberAsc(classId, roll)
                .stream()
                .map(this::toAttempt)
                .toList();
        return BaselineDtos.RollAttemptsResponse.builder()
                .rollNumber(roll)
                .attempts(attempts)
                .build();
    }

    private BaselineDtos.AttemptSummary toSummary(BaselineAttempt a) {
        return BaselineDtos.AttemptSummary.builder()
                .id(a.getId())
                .attemptNumber(a.getAttemptNumber())
                .percent(a.getPercent())
                .band(a.getBand())
                .correctCount(a.getCorrectCount())
                .totalQuestions(a.getTotalQuestions())
                .completedAt(a.getCompletedAt())
                .domainScores(fromJson(a.getDomainScoresJson()))
                .build();
    }

    private BaselineDtos.Attempt toAttempt(BaselineAttempt a) {
        return BaselineDtos.Attempt.builder()
                .id(a.getId())
                .attemptNumber(a.getAttemptNumber())
                .percent(a.getPercent())
                .band(a.getBand())
                .correctCount(a.getCorrectCount())
                .totalQuestions(a.getTotalQuestions())
                .completedAt(a.getCompletedAt())
                .domainScores(fromJson(a.getDomainScoresJson()))
                .classLevel(a.getClassLevel())
                .startedAt(a.getStartedAt())
                .createdAt(a.getCreatedAt())
                .answers(fromJson(a.getAnswersJson()))
                .build();
    }

    /** Numeric rolls first in numeric order, then non-numeric rolls lexicographically. */
    private static int compareRolls(String a, String b) {
        Long na = parseLong(a);
        Long nb = parseLong(b);
        if (na != null && nb != null) {
            int c = Long.compare(na, nb);
            return c != 0 ? c : a.compareTo(b);
        }
        if (na != null) return -1;
        if (nb != null) return 1;
        return a.compareTo(b);
    }

    private static Long parseLong(String s) {
        if (s == null) return null;
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String toJson(Object value) {
        if (value == null) return null;
        try {
            return JSON.writeValueAsString(JSON.valueToTree(value));
        } catch (JsonProcessingException | IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid JSON payload");
        }
    }

    /** Parses stored JSON into plain Map/List/scalars so Jackson 3 renders it as real JSON. */
    private static Object fromJson(String json) {
        if (json == null || json.isBlank()) return null;
        try {
            return JSON.readValue(json, Object.class);
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    private static String trimToNull(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }
}
