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

    /** Roster changes: move one roll's class-run rows (within the given runs of a class) to another roll. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE StudentActivityProgress p SET p.rollNumber = :toRoll WHERE p.runId IN :runIds AND p.rollNumber = :fromRoll")
    int moveRoll(@Param("runIds") List<UUID> runIds, @Param("fromRoll") String fromRoll, @Param("toRoll") String toRoll);

    /** Roster changes: park leftover rows on a roll nobody holds, so the roll can be reused (unique per row). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE StudentActivityProgress p SET p.rollNumber = CONCAT('orphan:', CAST(p.id AS String)) WHERE p.runId IN :runIds AND p.rollNumber = :roll")
    int orphanRoll(@Param("runIds") List<UUID> runIds, @Param("roll") String roll);
}
