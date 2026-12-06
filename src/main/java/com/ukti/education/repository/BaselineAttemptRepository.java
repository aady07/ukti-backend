package com.ukti.education.repository;

import com.ukti.education.entity.BaselineAttempt;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface BaselineAttemptRepository extends JpaRepository<BaselineAttempt, UUID> {

    @Query("SELECT COALESCE(MAX(a.attemptNumber), 0) FROM BaselineAttempt a WHERE a.classId = :classId AND a.rollNumber = :rollNumber")
    int findMaxAttemptNumber(@Param("classId") UUID classId, @Param("rollNumber") String rollNumber);

    List<BaselineAttempt> findByClassIdOrderByRollNumberAscAttemptNumberAsc(UUID classId);

    List<BaselineAttempt> findByClassIdAndRollNumberOrderByAttemptNumberAsc(UUID classId, String rollNumber);
}
