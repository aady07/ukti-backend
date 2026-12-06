package com.ukti.education.controller;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ukti.education.dto.AddStudentsRequest;
import com.ukti.education.dto.AddStudentsResponse;
import com.ukti.education.dto.AddTeacherRequest;
import com.ukti.education.dto.BaselineDtos;
import com.ukti.education.dto.ClassCreateRequest;
import com.ukti.education.dto.ClassLeaderboardResponse;
import com.ukti.education.dto.ClassModulesProgressResponse;
import com.ukti.education.dto.ClassResponse;
import com.ukti.education.dto.ClassUpdateRequest;
import com.ukti.education.dto.LastActivityResponse;
import com.ukti.education.dto.SchoolProgressOverviewResponse;
import com.ukti.education.dto.StudentModulesProgressResponse;
import com.ukti.education.dto.StudentResponse;
import com.ukti.education.dto.TeacherResponse;
import com.ukti.education.dto.RenumberStudentsRequest;
import com.ukti.education.dto.RestoreStudentRequest;
import com.ukti.education.dto.UpdateStudentRequest;
import com.ukti.education.service.StudentRosterException;
import org.springframework.dao.DataIntegrityViolationException;
import com.ukti.education.service.BaselineAttemptService;
import com.ukti.education.service.ModuleProgressAggregationService;
import com.ukti.education.service.SchoolAuthService;
import com.ukti.education.service.SchoolService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@RestController
@RequestMapping("/schools")
@RequiredArgsConstructor
@Slf4j
public class SchoolController {

    private final SchoolAuthService schoolAuthService;
    private final SchoolService schoolService;
    private final ModuleProgressAggregationService moduleProgressAggregationService;
    private final BaselineAttemptService baselineAttemptService;

    @GetMapping("/{schoolId}/classes")
    public ResponseEntity<?> listClasses(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable UUID schoolId) {

        Optional<SchoolAuthService.SchoolAuthContext> auth = schoolAuthService.resolveSchoolAuth(authorization);
        if (auth.isEmpty() || !auth.get().schoolId().equals(schoolId)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new UserController.ErrorResponse("UNAUTHORIZED", "Valid school admin or teacher JWT required"));
        }

        List<ClassResponse> classes = schoolService.listClasses(schoolId);
        return ResponseEntity.ok(classes);
    }

    @GetMapping("/{schoolId}/classes/{classId}")
    public ResponseEntity<?> getClass(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable UUID schoolId,
            @PathVariable UUID classId) {

        Optional<SchoolAuthService.SchoolAuthContext> auth = schoolAuthService.resolveSchoolAuth(authorization);
        if (auth.isEmpty() || !auth.get().schoolId().equals(schoolId)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new UserController.ErrorResponse("UNAUTHORIZED", "Valid school admin or teacher JWT required"));
        }

        Optional<ClassResponse> cls = schoolService.getClass(schoolId, classId);
        if (cls.isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(new UserController.ErrorResponse("NOT_FOUND", "Class not found"));
        }
        return ResponseEntity.ok(cls.get());
    }

    @GetMapping("/{schoolId}/classes/{classId}/teachers")
    public ResponseEntity<?> listTeachersForClass(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable UUID schoolId,
            @PathVariable UUID classId) {

        Optional<SchoolAuthService.SchoolAuthContext> auth = schoolAuthService.resolveSchoolAuth(authorization);
        if (auth.isEmpty() || !auth.get().schoolId().equals(schoolId)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new UserController.ErrorResponse("UNAUTHORIZED", "Valid school admin or teacher JWT required"));
        }

        Optional<ClassResponse> cls = schoolService.getClass(schoolId, classId);
        if (cls.isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(new UserController.ErrorResponse("NOT_FOUND", "Class not found"));
        }
        return ResponseEntity.ok(cls.get().getTeachers() != null ? cls.get().getTeachers() : List.of());
    }

    @PostMapping("/{schoolId}/classes")
    public ResponseEntity<?> createClass(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable UUID schoolId,
            @Valid @RequestBody ClassCreateRequest request) {

        Optional<SchoolAuthService.SchoolAuthContext> auth = schoolAuthService.resolveSchoolAuth(authorization);
        if (auth.isEmpty() || !auth.get().schoolId().equals(schoolId)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new UserController.ErrorResponse("UNAUTHORIZED", "Valid school admin or teacher JWT required"));
        }
        if (auth.get().isTeacher()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(new UserController.ErrorResponse("FORBIDDEN", "Only school admin can create classes"));
        }

        try {
            ClassResponse created = schoolService.createClass(schoolId, request);
            return ResponseEntity.status(HttpStatus.CREATED).body(created);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(new UserController.ErrorResponse("BAD_REQUEST", e.getMessage()));
        }
    }

    @PostMapping("/{schoolId}/classes/{classId}/students")
    public ResponseEntity<?> addStudents(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable UUID schoolId,
            @PathVariable UUID classId,
            @Valid @RequestBody AddStudentsRequest request) {

        Optional<SchoolAuthService.SchoolAuthContext> auth = schoolAuthService.resolveSchoolAuth(authorization);
        if (auth.isEmpty() || !auth.get().schoolId().equals(schoolId)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new UserController.ErrorResponse("UNAUTHORIZED", "Valid school admin or teacher JWT required"));
        }
        if (auth.get().isTeacher()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(new UserController.ErrorResponse("FORBIDDEN", "Only school admin can add students"));
        }

        AddStudentsResponse response = schoolService.addStudents(schoolId, classId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PatchMapping("/{schoolId}/classes/{classId}")
    public ResponseEntity<?> updateClass(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable UUID schoolId,
            @PathVariable UUID classId,
            @RequestBody(required = false) ClassUpdateRequest request) {

        Optional<SchoolAuthService.SchoolAuthContext> auth = schoolAuthService.resolveSchoolAuth(authorization);
        if (auth.isEmpty() || !auth.get().schoolId().equals(schoolId)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new UserController.ErrorResponse("UNAUTHORIZED", "Valid school admin or teacher JWT required"));
        }
        if (auth.get().isTeacher()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(new UserController.ErrorResponse("FORBIDDEN", "Only school admin can update classes"));
        }

        try {
            ClassResponse updated = schoolService.updateClassTeachers(schoolId, classId, request != null ? request : new ClassUpdateRequest());
            return ResponseEntity.ok(updated);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(new UserController.ErrorResponse("BAD_REQUEST", e.getMessage()));
        }
    }

    @DeleteMapping("/{schoolId}/teachers/{teacherId}")
    public ResponseEntity<?> deleteTeacher(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable UUID schoolId,
            @PathVariable UUID teacherId) {

        Optional<SchoolAuthService.SchoolAuthContext> auth = schoolAuthService.resolveSchoolAuth(authorization);
        if (auth.isEmpty() || !auth.get().schoolId().equals(schoolId)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new UserController.ErrorResponse("UNAUTHORIZED", "Valid school admin or teacher JWT required"));
        }
        if (auth.get().isTeacher()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(new UserController.ErrorResponse("FORBIDDEN", "Only school admin can delete teachers"));
        }

        try {
            schoolService.deleteTeacher(schoolId, teacherId);
            return ResponseEntity.noContent().build();
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(new UserController.ErrorResponse("NOT_FOUND", e.getMessage()));
        }
    }

    @GetMapping("/{schoolId}/classes/{classId}/students")
    public ResponseEntity<?> listStudents(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable UUID schoolId,
            @PathVariable UUID classId) {

        Optional<SchoolAuthService.SchoolAuthContext> auth = schoolAuthService.resolveSchoolAuth(authorization);
        if (auth.isEmpty() || !auth.get().schoolId().equals(schoolId)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new UserController.ErrorResponse("UNAUTHORIZED", "Valid school admin or teacher JWT required"));
        }

        List<StudentResponse> students = schoolService.listStudents(schoolId, classId);
        return ResponseEntity.ok(students);
    }

    // ---------------- Roster management (school admin only) ----------------

    /** Active + archived students of a class. */
    @GetMapping("/{schoolId}/classes/{classId}/roster")
    public ResponseEntity<?> getRoster(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable UUID schoolId,
            @PathVariable UUID classId) {
        ResponseEntity<?> denied = requireSchoolAdmin(authorization, schoolId, "manage students");
        if (denied != null) return denied;
        return rosterCall(() -> schoolService.getRoster(schoolId, classId));
    }

    /** Edit a student's name and/or roll number. */
    @PatchMapping("/{schoolId}/classes/{classId}/students/{studentId}")
    public ResponseEntity<?> updateStudent(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable UUID schoolId,
            @PathVariable UUID classId,
            @PathVariable String studentId,
            @Valid @RequestBody UpdateStudentRequest request) {
        ResponseEntity<?> denied = requireSchoolAdmin(authorization, schoolId, "edit students");
        if (denied != null) return denied;
        return rosterCall(() -> schoolService.updateStudent(schoolId, classId, studentId, request));
    }

    /** Save several roll-number changes at once (swaps / reorders). All-or-nothing. */
    @PostMapping("/{schoolId}/classes/{classId}/students/renumber")
    public ResponseEntity<?> renumberStudents(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable UUID schoolId,
            @PathVariable UUID classId,
            @Valid @RequestBody RenumberStudentsRequest request) {
        ResponseEntity<?> denied = requireSchoolAdmin(authorization, schoolId, "change roll numbers");
        if (denied != null) return denied;
        return rosterCall(() -> schoolService.renumberStudents(schoolId, classId, request));
    }

    /** Archive a student: hidden from the class, roll freed, progress kept. */
    @PostMapping("/{schoolId}/classes/{classId}/students/{studentId}/archive")
    public ResponseEntity<?> archiveStudent(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable UUID schoolId,
            @PathVariable UUID classId,
            @PathVariable String studentId) {
        ResponseEntity<?> denied = requireSchoolAdmin(authorization, schoolId, "archive students");
        if (denied != null) return denied;
        return rosterCall(() -> schoolService.archiveStudent(schoolId, classId, studentId));
    }

    /** Restore an archived student (optional body: { "rollNumber": "12" }). */
    @PostMapping("/{schoolId}/classes/{classId}/students/{studentId}/restore")
    public ResponseEntity<?> restoreStudent(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable UUID schoolId,
            @PathVariable UUID classId,
            @PathVariable String studentId,
            @Valid @RequestBody(required = false) RestoreStudentRequest request) {
        ResponseEntity<?> denied = requireSchoolAdmin(authorization, schoolId, "restore students");
        if (denied != null) return denied;
        return rosterCall(() -> schoolService.restoreStudent(schoolId, classId, studentId, request));
    }

    /** Null when the caller is this school's admin; otherwise the 401/403 response to return. */
    private ResponseEntity<?> requireSchoolAdmin(String authorization, UUID schoolId, String action) {
        Optional<SchoolAuthService.SchoolAuthContext> auth = schoolAuthService.resolveSchoolAuth(authorization);
        if (auth.isEmpty() || !auth.get().schoolId().equals(schoolId)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new UserController.ErrorResponse("UNAUTHORIZED", "Valid school admin JWT required"));
        }
        if (auth.get().isTeacher()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(new UserController.ErrorResponse("FORBIDDEN", "Only school admin can " + action));
        }
        return null;
    }

    private ResponseEntity<?> rosterCall(java.util.function.Supplier<?> action) {
        try {
            return ResponseEntity.ok(action.get());
        } catch (StudentRosterException e) {
            HttpStatus status = switch (e.getCode()) {
                case "NOT_FOUND" -> HttpStatus.NOT_FOUND;
                case "ROLL_TAKEN" -> HttpStatus.CONFLICT;
                default -> HttpStatus.BAD_REQUEST;
            };
            return ResponseEntity.status(status).body(new UserController.ErrorResponse(e.getCode(), e.getMessage()));
        } catch (DataIntegrityViolationException e) {
            log.warn("Roster change rejected by database constraint: {}", e.getMostSpecificCause().getMessage());
            return ResponseEntity.status(HttpStatus.CONFLICT).body(new UserController.ErrorResponse("ROLL_TAKEN",
                    "Could not save: old class records still use one of these roll numbers. Nothing was changed."));
        }
    }

    @GetMapping("/{schoolId}/teachers")
    public ResponseEntity<?> listTeachers(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable UUID schoolId) {

        Optional<SchoolAuthService.SchoolAuthContext> auth = schoolAuthService.resolveSchoolAuth(authorization);
        if (auth.isEmpty() || !auth.get().schoolId().equals(schoolId)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new UserController.ErrorResponse("UNAUTHORIZED", "Valid school admin or teacher JWT required"));
        }

        List<TeacherResponse> teachers = schoolService.listTeachers(schoolId);
        return ResponseEntity.ok(teachers);
    }

    @PostMapping("/{schoolId}/teachers")
    public ResponseEntity<?> addTeacher(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable UUID schoolId,
            @Valid @RequestBody AddTeacherRequest request) {

        Optional<SchoolAuthService.SchoolAuthContext> auth = schoolAuthService.resolveSchoolAuth(authorization);
        if (auth.isEmpty() || !auth.get().schoolId().equals(schoolId)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new UserController.ErrorResponse("UNAUTHORIZED", "Valid school admin or teacher JWT required"));
        }
        if (auth.get().isTeacher()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(new UserController.ErrorResponse("FORBIDDEN", "Only school admin can add teachers"));
        }

        try {
            TeacherResponse created = schoolService.addTeacher(schoolId, request);
            return ResponseEntity.status(HttpStatus.CREATED).body(created);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(new UserController.ErrorResponse("BAD_REQUEST", e.getMessage()));
        }
    }

    /**
     * Get progress overview for school admin dashboard.
     * Returns admin's progress + all students' progress by class in one call.
     * Optional query param: totalActivities (e.g. 45) for percent calculation.
     */
    @GetMapping("/{schoolId}/progress/overview")
    public ResponseEntity<?> getProgressOverview(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable UUID schoolId,
            @RequestParam(value = "totalActivities", required = false) Integer totalActivities) {

        Optional<SchoolAuthService.SchoolAuthContext> auth = schoolAuthService.resolveSchoolAuth(authorization);
        if (auth.isEmpty() || !auth.get().schoolId().equals(schoolId)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new UserController.ErrorResponse("UNAUTHORIZED", "Valid school admin or teacher JWT required"));
        }

        SchoolAuthService.SchoolAuthContext ctx = auth.get();
        java.util.Set<UUID> classIdsToInclude = ctx.isTeacher() && ctx.teacherId() != null
                ? schoolService.getTeacherClassIds(ctx.teacherId())
                : null;
        SchoolProgressOverviewResponse response = schoolService.getProgressOverview(
                schoolId, ctx.adminOrTeacherUserId(), totalActivities, classIdsToInclude);
        return ResponseEntity.ok(response);
    }

    /**
     * Last activity completed by any student in this class.
     * 404 if no activity in class.
     */
    @GetMapping("/{schoolId}/classes/{classId}/last-activity")
    public ResponseEntity<?> getLastActivity(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable UUID schoolId,
            @PathVariable UUID classId) {

        Optional<SchoolAuthService.SchoolAuthContext> auth = schoolAuthService.resolveSchoolAuth(authorization);
        if (auth.isEmpty() || !auth.get().schoolId().equals(schoolId)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new UserController.ErrorResponse("UNAUTHORIZED", "Valid school admin or teacher JWT required"));
        }
        SchoolAuthService.SchoolAuthContext ctx = auth.get();
        if (!schoolService.canAccessClass(schoolId, classId, ctx.isTeacher() ? ctx.teacherId() : null)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(new UserController.ErrorResponse("FORBIDDEN", "Class not found or access denied"));
        }

        Optional<LastActivityResponse> response = schoolService.getLastActivity(schoolId, classId);
        return response.map(ResponseEntity::ok)
                .orElse(ResponseEntity.status(HttpStatus.NOT_FOUND).build());
    }

    /**
     * Class leaderboard: top students by completed activities count.
     * limit defaults to 3.
     */
    @GetMapping("/{schoolId}/classes/{classId}/leaderboard")
    public ResponseEntity<?> getClassLeaderboard(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable UUID schoolId,
            @PathVariable UUID classId,
            @RequestParam(value = "limit", defaultValue = "3") int limit) {

        Optional<SchoolAuthService.SchoolAuthContext> auth = schoolAuthService.resolveSchoolAuth(authorization);
        if (auth.isEmpty() || !auth.get().schoolId().equals(schoolId)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new UserController.ErrorResponse("UNAUTHORIZED", "Valid school admin or teacher JWT required"));
        }
        SchoolAuthService.SchoolAuthContext ctx = auth.get();
        if (!schoolService.canAccessClass(schoolId, classId, ctx.isTeacher() ? ctx.teacherId() : null)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(new UserController.ErrorResponse("FORBIDDEN", "Class not found or access denied"));
        }

        ClassLeaderboardResponse response = schoolService.getClassLeaderboard(schoolId, classId, limit);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/{schoolId}/classes/{classId}/students/{rollNumber}/modules/progress")
    public ResponseEntity<?> getStudentModulesProgress(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable UUID schoolId,
            @PathVariable UUID classId,
            @PathVariable String rollNumber) {

        Optional<SchoolAuthService.SchoolAuthContext> auth = schoolAuthService.resolveSchoolAuth(authorization);
        if (auth.isEmpty() || !auth.get().schoolId().equals(schoolId)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new UserController.ErrorResponse("UNAUTHORIZED", "Valid school admin or teacher JWT required"));
        }
        SchoolAuthService.SchoolAuthContext ctx = auth.get();
        if (!schoolService.canAccessClass(schoolId, classId, ctx.isTeacher() ? ctx.teacherId() : null)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(new UserController.ErrorResponse("FORBIDDEN", "Class not found or access denied"));
        }

        Optional<StudentModulesProgressResponse> response =
                moduleProgressAggregationService.getStudentModuleProgress(schoolId, classId, rollNumber);
        if (response.isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(new UserController.ErrorResponse("NOT_FOUND", "Student not found"));
        }
        return ResponseEntity.ok(response.get());
    }

    @GetMapping("/{schoolId}/classes/{classId}/modules/progress")
    public ResponseEntity<?> getClassModulesProgress(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable UUID schoolId,
            @PathVariable UUID classId) {

        Optional<SchoolAuthService.SchoolAuthContext> auth = schoolAuthService.resolveSchoolAuth(authorization);
        if (auth.isEmpty() || !auth.get().schoolId().equals(schoolId)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new UserController.ErrorResponse("UNAUTHORIZED", "Valid school admin or teacher JWT required"));
        }
        SchoolAuthService.SchoolAuthContext ctx = auth.get();
        if (!schoolService.canAccessClass(schoolId, classId, ctx.isTeacher() ? ctx.teacherId() : null)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(new UserController.ErrorResponse("FORBIDDEN", "Class not found or access denied"));
        }

        ClassModulesProgressResponse response = moduleProgressAggregationService.getClassModuleProgress(schoolId, classId);
        return ResponseEntity.ok(response);
    }

    /**
     * Record one baseline assessment attempt for a roll. Attempts are append-only (never overwritten).
     */
    @PostMapping("/{schoolId}/classes/{classId}/baseline/attempts")
    public ResponseEntity<?> createBaselineAttempt(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable UUID schoolId,
            @PathVariable UUID classId,
            @RequestBody BaselineDtos.CreateAttemptRequest request) {

        Optional<SchoolAuthService.SchoolAuthContext> auth = schoolAuthService.resolveSchoolAuth(authorization);
        if (auth.isEmpty() || !auth.get().schoolId().equals(schoolId)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new UserController.ErrorResponse("UNAUTHORIZED", "Valid school admin or teacher JWT required"));
        }
        SchoolAuthService.SchoolAuthContext ctx = auth.get();
        if (!schoolService.canAccessClass(schoolId, classId, ctx.isTeacher() ? ctx.teacherId() : null)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(new UserController.ErrorResponse("FORBIDDEN", "Class not found or access denied"));
        }

        // attemptNumber is max+1; a concurrent insert for the same roll hits the unique constraint -> retry.
        for (int tries = 0; tries < 3; tries++) {
            try {
                BaselineDtos.Attempt created = baselineAttemptService.createAttempt(schoolId, classId, request);
                return ResponseEntity.status(HttpStatus.CREATED).body(created);
            } catch (IllegalArgumentException e) {
                return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                        .body(new UserController.ErrorResponse("BAD_REQUEST", e.getMessage()));
            } catch (DataIntegrityViolationException e) {
                log.warn("Baseline attempt insert conflict for class {} (try {}): {}", classId, tries + 1, e.getMessage());
            }
        }
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new UserController.ErrorResponse("CONFLICT", "Could not allocate attempt number, please retry"));
    }

    /** Per-roll baseline summary for a class: attempt count, first and latest attempt. */
    @GetMapping("/{schoolId}/classes/{classId}/baseline/summary")
    public ResponseEntity<?> getBaselineSummary(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable UUID schoolId,
            @PathVariable UUID classId) {

        Optional<SchoolAuthService.SchoolAuthContext> auth = schoolAuthService.resolveSchoolAuth(authorization);
        if (auth.isEmpty() || !auth.get().schoolId().equals(schoolId)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new UserController.ErrorResponse("UNAUTHORIZED", "Valid school admin or teacher JWT required"));
        }
        SchoolAuthService.SchoolAuthContext ctx = auth.get();
        if (!schoolService.canAccessClass(schoolId, classId, ctx.isTeacher() ? ctx.teacherId() : null)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(new UserController.ErrorResponse("FORBIDDEN", "Class not found or access denied"));
        }

        return ResponseEntity.ok(baselineAttemptService.getClassSummary(schoolId, classId));
    }

    /** All baseline attempts for one roll in a class, ordered by attemptNumber ascending (includes answers). */
    @GetMapping("/{schoolId}/classes/{classId}/baseline/rolls/{rollNumber}/attempts")
    public ResponseEntity<?> getBaselineRollAttempts(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable UUID schoolId,
            @PathVariable UUID classId,
            @PathVariable String rollNumber) {

        Optional<SchoolAuthService.SchoolAuthContext> auth = schoolAuthService.resolveSchoolAuth(authorization);
        if (auth.isEmpty() || !auth.get().schoolId().equals(schoolId)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new UserController.ErrorResponse("UNAUTHORIZED", "Valid school admin or teacher JWT required"));
        }
        SchoolAuthService.SchoolAuthContext ctx = auth.get();
        if (!schoolService.canAccessClass(schoolId, classId, ctx.isTeacher() ? ctx.teacherId() : null)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(new UserController.ErrorResponse("FORBIDDEN", "Class not found or access denied"));
        }

        return ResponseEntity.ok(baselineAttemptService.getRollAttempts(classId, rollNumber));
    }
}
