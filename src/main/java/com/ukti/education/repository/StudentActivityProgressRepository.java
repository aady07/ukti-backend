package com.ukti.education.repository;

import com.ukti.education.entity.StudentActivityProgress;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Modifying;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface StudentActivityProgressRepository extends JpaRepository<StudentActivityProgress, UUID> {

    Optional<StudentActivityProgress> findByRunIdAndIdempotencyKey(UUID runId, String idempotencyKey);

    List<StudentActivityProgress> findByRunIdAndSectionIdAndRollNumberOrderByCreatedAtAsc(
            UUID runId, String sectionId, String rollNumber);

    /** Roster changes: every class-run attempt row of one student carries the new roll. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE StudentActivityProgress p SET p.rollNumber = :rollNumber WHERE p.studentUserId = :studentUserId")
    int updateRollNumberForStudent(@Param("studentUserId") UUID studentUserId, @Param("rollNumber") String rollNumber);
}
