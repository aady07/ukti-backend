package com.ukti.education.service;

import com.ukti.education.dto.AddStudentsRequest;
import com.ukti.education.dto.AddStudentsResponse;
import com.ukti.education.dto.AddTeacherRequest;
import com.ukti.education.dto.ClassCreateRequest;
import com.ukti.education.dto.ClassLeaderboardResponse;
import com.ukti.education.dto.ClassResponse;
import com.ukti.education.dto.ClassTeacherSummary;
import com.ukti.education.dto.ClassUpdateRequest;
import com.ukti.education.dto.LastActivityResponse;
import com.ukti.education.dto.TeacherResponse;
import com.ukti.education.dto.SchoolProgressOverviewResponse;
import com.ukti.education.dto.StudentResponse;
import com.ukti.education.entity.SchoolClass;
import com.ukti.education.entity.User;
import com.ukti.education.repository.SchoolClassRepository;
import com.ukti.education.repository.UserActivityProgressRepository;
import com.ukti.education.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class SchoolService {

    private static final String USER_TYPE_STUDENT = "student";
    /** Archived students keep their row (and all progress) but drop out of every 'student' lookup. */
    private static final String USER_TYPE_STUDENT_ARCHIVED = "student_archived";
    /** Class-run rows of an archived student hold this instead of a real roll, so the roll can be reused. */
    private static final String ARCHIVED_ROLL_PREFIX = "archived:";
    /** Interim roll used while several rolls move at once (swaps / chains) under unique constraints. */
    private static final String TEMP_ROLL_PREFIX = "tmp:";

    private final SchoolClassRepository schoolClassRepository;
    private final UserRepository userRepository;
    private final UserActivityProgressRepository userActivityProgressRepository;
    private final TeacherService teacherService;
    private final ActivityLogicalCompletionService activityLogicalCompletionService;
    private final com.ukti.education.repository.TeacherRepository teacherRepository;
    private final com.ukti.education.repository.TeacherClassRepository teacherClassRepository;
    private final com.ukti.education.repository.StudentActivityProgressRepository studentActivityProgressRepository;
    private final com.ukti.education.repository.StudentSectionProgressRepository studentSectionProgressRepository;
    private final com.ukti.education.repository.ActivityEngagementSessionRepository activityEngagementSessionRepository;
    private final com.ukti.education.repository.ClassModuleRunRepository classModuleRunRepository;

    public List<ClassResponse> listClasses(UUID schoolId) {
        List<SchoolClass> classes = schoolClassRepository.findBySchoolIdOrderByName(schoolId);
        List<ClassResponse> result = new ArrayList<>();
        for (SchoolClass c : classes) {
            result.add(buildClassResponse(schoolId, c));
        }
        return result;
    }

    public Optional<ClassResponse> getClass(UUID schoolId, UUID classId) {
        return schoolClassRepository.findById(classId)
                .filter(c -> c.getSchoolId().equals(schoolId))
                .map(c -> buildClassResponse(schoolId, c));
    }

    /**
     * Same shape as each item in GET /classes: id, name, studentCount, teacherId, teacherName, teachers[].
     */
    public ClassResponse buildClassResponse(UUID schoolId, SchoolClass c) {
        long count = userRepository.findBySchoolUuidAndClassIdAndUserTypeOrderByRollNumber(schoolId, c.getId(), USER_TYPE_STUDENT).size();
        List<com.ukti.education.entity.TeacherClass> assignments = teacherClassRepository.findByClassId(c.getId());
        List<ClassTeacherSummary> teachers = new ArrayList<>();
        for (com.ukti.education.entity.TeacherClass tc : assignments) {
            teacherRepository.findById(tc.getTeacherId()).ifPresent(t ->
                    teachers.add(ClassTeacherSummary.builder()
                            .id(t.getId().toString())
                            .name(t.getName())
                            .email(t.getEmail())
                            .mainTeacher(tc.getIsMainTeacher())
                            .build()));
        }
        String teacherId = null;
        String teacherName = null;
        if (!assignments.isEmpty()) {
            com.ukti.education.entity.TeacherClass tc = assignments.stream()
                    .filter(a -> Boolean.TRUE.equals(a.getIsMainTeacher()))
                    .findFirst()
                    .orElse(assignments.get(0));
            var teacherOpt = teacherRepository.findById(tc.getTeacherId());
            if (teacherOpt.isPresent()) {
                var t = teacherOpt.get();
                teacherId = t.getId().toString();
                teacherName = t.getName() != null ? t.getName() : t.getEmail();
            }
        }
        return ClassResponse.builder()
                .id(c.getId().toString())
                .name(c.getName())
                .studentCount((int) count)
                .teacherId(teacherId)
                .teacherName(teacherName)
                .teachers(teachers)
                .build();
    }

    @Transactional
    public ClassResponse updateClassTeachers(UUID schoolId, UUID classId, ClassUpdateRequest request) {
        if (!schoolClassRepository.findById(classId).filter(c -> c.getSchoolId().equals(schoolId)).isPresent()) {
            throw new IllegalArgumentException("Class not found or does not belong to school");
        }
        if (request.getTeacherIds() != null) {
            List<UUID> ids = new ArrayList<>();
            for (String s : request.getTeacherIds()) {
                if (s != null && !s.isBlank()) {
                    ids.add(UUID.fromString(s.trim()));
                }
            }
            teacherService.replaceTeachersForClass(schoolId, classId, ids);
        } else if (request.getTeacherId() != null) {
            if (request.getTeacherId().isBlank()) {
                teacherService.replaceTeachersForClass(schoolId, classId, List.of());
            } else {
                teacherService.replaceTeachersForClass(schoolId, classId, List.of(UUID.fromString(request.getTeacherId().trim())));
            }
        }
        SchoolClass c = schoolClassRepository.findById(classId).orElseThrow();
        return buildClassResponse(schoolId, c);
    }

    public ClassResponse createClass(UUID schoolId, ClassCreateRequest request) {
        if (schoolClassRepository.existsBySchoolIdAndName(schoolId, request.getName())) {
            throw new IllegalArgumentException("Class with name '" + request.getName() + "' already exists");
        }
        SchoolClass schoolClass = SchoolClass.builder()
                .schoolId(schoolId)
                .name(request.getName())
                .build();
        schoolClass = schoolClassRepository.save(schoolClass);

        if (request.getTeacherId() != null && !request.getTeacherId().isBlank()) {
            try {
                UUID teacherId = UUID.fromString(request.getTeacherId().trim());
                if (teacherRepository.findById(teacherId).filter(t -> t.getSchoolId().equals(schoolId)).isPresent()) {
                    teacherClassRepository.save(com.ukti.education.entity.TeacherClass.builder()
                            .teacherId(teacherId)
                            .classId(schoolClass.getId())
                            .isMainTeacher(true)
                            .build());
                }
            } catch (IllegalArgumentException ignored) {
            }
        }

        return buildClassResponse(schoolId, schoolClass);
    }

    public TeacherResponse addTeacher(UUID schoolId, AddTeacherRequest request) {
        return teacherService.addTeacher(schoolId, request);
    }

    public void deleteTeacher(UUID schoolId, UUID teacherId) {
        teacherService.deleteTeacher(schoolId, teacherId);
    }

    public List<TeacherResponse> listTeachers(UUID schoolId) {
        return teacherService.listTeachers(schoolId);
    }

    @Transactional
    public AddStudentsResponse addStudents(UUID schoolId, UUID classId, AddStudentsRequest request) {
        List<StudentResponse> created = new ArrayList<>();
        for (AddStudentsRequest.StudentInput input : request.getStudents()) {
            if (userRepository.existsBySchoolUuidAndClassIdAndRollNumberAndUserType(schoolId, classId, input.getRollNumber(), USER_TYPE_STUDENT)) {
                log.warn("Skipping duplicate roll number {} in class {}", input.getRollNumber(), classId);
                continue;
            }
            User student = User.builder()
                    .userType(USER_TYPE_STUDENT)
                    .schoolUuid(schoolId)
                    .classId(classId)
                    .rollNumber(input.getRollNumber())
                    .displayName(input.getName())
                    .cognitoSub(null)
                    .email(null)
                    .passwordHash("STUDENT")
                    .build();
            student = userRepository.save(student);
            created.add(StudentResponse.builder()
                    .id(student.getId().toString())
                    .rollNumber(student.getRollNumber())
                    .name(student.getDisplayName())
                    .build());
        }
        return AddStudentsResponse.builder().created(created).build();
    }

    public Set<UUID> getTeacherClassIds(UUID teacherId) {
        return teacherClassRepository.findByTeacherId(teacherId).stream()
                .map(com.ukti.education.entity.TeacherClass::getClassId)
                .collect(Collectors.toSet());
    }

    /**
     * Verifies the class exists, belongs to the school, and (if teacher) the teacher is assigned to it.
     */
    public boolean canAccessClass(UUID schoolId, UUID classId, UUID teacherIdOrNull) {
        Optional<SchoolClass> cls = schoolClassRepository.findById(classId);
        if (cls.isEmpty() || !cls.get().getSchoolId().equals(schoolId)) return false;
        if (teacherIdOrNull != null && !teacherClassRepository.existsByTeacherIdAndClassId(teacherIdOrNull, classId)) {
            return false;
        }
        return true;
    }

    /**
     * Returns the most recent activity completed by any student in this class.
     * Empty if no activity in class.
     */
    public Optional<LastActivityResponse> getLastActivity(UUID schoolId, UUID classId) {
        List<com.ukti.education.entity.UserActivityProgress> latest = userActivityProgressRepository
                .findLatestBySchoolAndClass(schoolId, classId, PageRequest.of(0, 1));
        if (latest.isEmpty()) return Optional.empty();

        com.ukti.education.entity.UserActivityProgress p = latest.get(0);
        User student = p.getUser();
        return Optional.of(LastActivityResponse.builder()
                .lastActivity(LastActivityResponse.LastActivity.builder()
                        .activityId(p.getActivitySlug())
                        .activityLabel(humanizeActivitySlug(p.getActivitySlug()))
                        .unitId(p.getUnitSlug())
                        .completedAt(p.getCompletedAt())
                        .rollNumber(student != null ? student.getRollNumber() : null)
                        .studentName(student != null ? student.getDisplayName() : null)
                        .build())
                .build());
    }

    /**
     * Returns top N students by completed activities count in this class.
     */
    public ClassLeaderboardResponse getClassLeaderboard(UUID schoolId, UUID classId, int limit) {
        List<User> students = userRepository.findBySchoolUuidAndClassIdAndUserTypeOrderByRollNumber(schoolId, classId, USER_TYPE_STUDENT);
        List<ClassLeaderboardResponse.LeaderboardEntry> leaderboard = new ArrayList<>();
        List<User> sorted = students.stream()
                .sorted((a, b) -> Long.compare(
                        userActivityProgressRepository.countByUserId(b.getId()),
                        userActivityProgressRepository.countByUserId(a.getId())))
                .limit(Math.max(1, limit))
                .toList();
        for (int i = 0; i < sorted.size(); i++) {
            User s = sorted.get(i);
            long count = userActivityProgressRepository.countByUserId(s.getId());
            leaderboard.add(ClassLeaderboardResponse.LeaderboardEntry.builder()
                    .rank(i + 1)
                    .rollNumber(s.getRollNumber())
                    .name(s.getDisplayName())
                    .completedCount((int) count)
                    .build());
        }
        return ClassLeaderboardResponse.builder().leaderboard(leaderboard).build();
    }

    private static String humanizeActivitySlug(String slug) {
        if (slug == null || slug.isBlank()) return slug;
        return java.util.Arrays.stream(slug.split("-"))
                .map(word -> word.isEmpty() ? "" : word.substring(0, 1).toUpperCase() + word.substring(1).toLowerCase())
                .collect(Collectors.joining(" "));
    }

    public List<StudentResponse> listStudents(UUID schoolId, UUID classId) {
        List<User> students = new ArrayList<>(
                userRepository.findBySchoolUuidAndClassIdAndUserTypeOrderByRollNumber(schoolId, classId, USER_TYPE_STUDENT));
        // DB order is text (1, 10, 2…) — present rolls in number order (1, 2, … 10).
        students.sort((a, b) -> compareRollNumbers(a.getRollNumber(), b.getRollNumber()));
        List<StudentResponse> result = new ArrayList<>();
        for (User s : students) {
            result.add(StudentResponse.builder()
                    .id(s.getId().toString())
                    .rollNumber(s.getRollNumber())
                    .name(s.getDisplayName())
                    .build());
        }
        return result;
    }

    // ------------------------------------------------------------------------------------------------
    // Roster management (school admin): edit, renumber, archive, restore.
    // Progress in user_activity_progress is keyed by the student's id, so it never moves.
    // Class-run tables (student_activity_progress, student_section_progress, activity_engagement_session)
    // store the roll as text and are kept in step here, inside the same transaction.
    // ------------------------------------------------------------------------------------------------

    /** Natural roll order: numbers numerically (2 before 10), then any non-numeric rolls alphabetically. */
    public static int compareRollNumbers(String a, String b) {
        String x = a == null ? "" : a.trim();
        String y = b == null ? "" : b.trim();
        boolean xNum = x.matches("\\d{1,9}");
        boolean yNum = y.matches("\\d{1,9}");
        if (xNum && yNum) return Integer.compare(Integer.parseInt(x), Integer.parseInt(y));
        if (xNum) return -1;
        if (yNum) return 1;
        return x.compareToIgnoreCase(y);
    }

    public List<StudentResponse> listArchivedStudents(UUID schoolId, UUID classId) {
        List<User> archived = new ArrayList<>(
                userRepository.findBySchoolUuidAndClassIdAndUserType(schoolId, classId, USER_TYPE_STUDENT_ARCHIVED));
        archived.sort(java.util.Comparator.comparing(User::getArchivedAt,
                java.util.Comparator.nullsLast(java.util.Comparator.reverseOrder())));
        List<StudentResponse> result = new ArrayList<>();
        for (User s : archived) {
            result.add(StudentResponse.builder()
                    .id(s.getId().toString())
                    .rollNumber(s.getRollNumber())
                    .name(s.getDisplayName())
                    .archivedAt(s.getArchivedAt() != null ? s.getArchivedAt().toString() : null)
                    .build());
        }
        return result;
    }

    public com.ukti.education.dto.ClassRosterResponse getRoster(UUID schoolId, UUID classId) {
        requireClassInSchool(schoolId, classId);
        return com.ukti.education.dto.ClassRosterResponse.builder()
                .students(listStudents(schoolId, classId))
                .archived(listArchivedStudents(schoolId, classId))
                .build();
    }

    /** Change a student's name and/or roll number. */
    @Transactional
    public com.ukti.education.dto.ClassRosterResponse updateStudent(
            UUID schoolId, UUID classId, String studentId, com.ukti.education.dto.UpdateStudentRequest request) {
        requireClassInSchool(schoolId, classId);
        User student = loadStudent(schoolId, classId, studentId, USER_TYPE_STUDENT);

        if (request.getName() != null) {
            String name = request.getName().trim();
            if (name.isEmpty()) {
                throw new StudentRosterException("BAD_REQUEST", "Name can't be empty.");
            }
            if (!name.equals(student.getDisplayName())) {
                student.setDisplayName(name);
                userRepository.save(student);
            }
        }
        if (request.getRollNumber() != null) {
            String roll = normalizeRoll(request.getRollNumber());
            if (!roll.equals(student.getRollNumber())) {
                java.util.Map<UUID, String> change = new java.util.LinkedHashMap<>();
                change.put(student.getId(), roll);
                applyRollChanges(schoolId, classId, change);
            }
        }
        return getRoster(schoolId, classId);
    }

    /** Apply several roll changes together (swaps and chains allowed). All-or-nothing. */
    @Transactional
    public com.ukti.education.dto.ClassRosterResponse renumberStudents(
            UUID schoolId, UUID classId, com.ukti.education.dto.RenumberStudentsRequest request) {
        requireClassInSchool(schoolId, classId);
        java.util.Map<UUID, String> changes = new java.util.LinkedHashMap<>();
        for (com.ukti.education.dto.RenumberStudentsRequest.Change c : request.getChanges()) {
            UUID id = parseStudentId(c.getStudentId());
            String roll = normalizeRoll(c.getRollNumber());
            String previous = changes.put(id, roll);
            if (previous != null && !previous.equals(roll)) {
                throw new StudentRosterException("BAD_REQUEST", "The same student was given two different roll numbers.");
            }
        }
        applyRollChanges(schoolId, classId, changes);
        return getRoster(schoolId, classId);
    }

    /** Archive: hide from the class, free the roll, keep all progress (restorable). */
    @Transactional
    public com.ukti.education.dto.ClassRosterResponse archiveStudent(UUID schoolId, UUID classId, String studentId) {
        requireClassInSchool(schoolId, classId);
        User student = loadStudent(schoolId, classId, studentId, USER_TYPE_STUDENT);
        UUID id = student.getId();
        String oldRoll = student.getRollNumber();

        List<UUID> runIds = classRunIds(schoolId, classId);
        moveRunRoll(runIds, oldRoll, ARCHIVED_ROLL_PREFIX + id);
        activityEngagementSessionRepository.updateRollNumberForUser(id, ARCHIVED_ROLL_PREFIX + id);
        for (com.ukti.education.entity.ClassModuleRun run : classModuleRunRepository.findBySchoolIdAndClassId(schoolId, classId)) {
            if (oldRoll != null && oldRoll.equals(run.getLastRollNumber())) {
                run.setLastRollNumber(null);
                classModuleRunRepository.save(run);
            }
        }
        User fresh = userRepository.findById(id)
                .orElseThrow(() -> new StudentRosterException("NOT_FOUND", "Student not found."));
        fresh.setUserType(USER_TYPE_STUDENT_ARCHIVED);
        fresh.setArchivedAt(java.time.Instant.now());
        userRepository.save(fresh);
        log.info("Archived student {} (roll {}) in class {}", id, oldRoll, classId);
        return getRoster(schoolId, classId);
    }

    /** Restore an archived student, on their old roll or on the roll given. */
    @Transactional
    public com.ukti.education.dto.ClassRosterResponse restoreStudent(
            UUID schoolId, UUID classId, String studentId, com.ukti.education.dto.RestoreStudentRequest request) {
        requireClassInSchool(schoolId, classId);
        User student = loadStudent(schoolId, classId, studentId, USER_TYPE_STUDENT_ARCHIVED);
        String requested = request != null ? request.getRollNumber() : null;
        String roll = normalizeRoll(requested != null && !requested.isBlank() ? requested : student.getRollNumber());

        for (User other : userRepository.findBySchoolUuidAndClassIdAndUserType(schoolId, classId, USER_TYPE_STUDENT)) {
            if (roll.equals(other.getRollNumber())) {
                throw new StudentRosterException("ROLL_TAKEN", String.format(
                        "Roll %s is now used by %s. Choose another roll number to restore %s.",
                        roll, displayName(other), displayName(student)));
            }
        }
        UUID id = student.getId();
        List<UUID> runIds = classRunIds(schoolId, classId);
        orphanRunRoll(runIds, roll); // leftover rows on the target roll belong to nobody active
        moveRunRoll(runIds, ARCHIVED_ROLL_PREFIX + id, roll);
        activityEngagementSessionRepository.updateRollNumberForUser(id, roll);
        User fresh = userRepository.findById(id)
                .orElseThrow(() -> new StudentRosterException("NOT_FOUND", "Student not found."));
        fresh.setUserType(USER_TYPE_STUDENT);
        fresh.setArchivedAt(null);
        fresh.setRollNumber(roll);
        userRepository.save(fresh);
        log.info("Restored student {} on roll {} in class {}", id, roll, classId);
        return getRoster(schoolId, classId);
    }

    /**
     * Validate and apply roll moves for active students of a class. Class-run rows move in two phases
     * (first to a temporary roll, then to the final roll) so swaps never trip the unique constraints.
     */
    private void applyRollChanges(UUID schoolId, UUID classId, java.util.Map<UUID, String> requested) {
        List<User> active = userRepository.findBySchoolUuidAndClassIdAndUserType(schoolId, classId, USER_TYPE_STUDENT);
        java.util.Map<UUID, User> byId = new java.util.HashMap<>();
        for (User u : active) byId.put(u.getId(), u);

        java.util.Map<UUID, String> moves = new java.util.LinkedHashMap<>();
        for (java.util.Map.Entry<UUID, String> e : requested.entrySet()) {
            User u = byId.get(e.getKey());
            if (u == null) {
                throw new StudentRosterException("NOT_FOUND", "A student in this change is not in this class (or is archived).");
            }
            if (!e.getValue().equals(u.getRollNumber())) moves.put(e.getKey(), e.getValue());
        }
        if (moves.isEmpty()) return;

        // Final roll of every active student; a clash is only reported if it involves someone being moved.
        java.util.Map<String, List<User>> byFinalRoll = new java.util.HashMap<>();
        for (User u : active) {
            String finalRoll = moves.getOrDefault(u.getId(), u.getRollNumber());
            byFinalRoll.computeIfAbsent(finalRoll, k -> new ArrayList<>()).add(u);
        }
        for (java.util.Map.Entry<String, List<User>> e : byFinalRoll.entrySet()) {
            List<User> holders = e.getValue();
            if (holders.size() < 2) continue;
            boolean involvesMove = holders.stream().anyMatch(u -> moves.containsKey(u.getId()));
            if (!involvesMove) continue;
            List<User> staying = holders.stream().filter(u -> !moves.containsKey(u.getId())).toList();
            if (staying.size() == 1) {
                throw new StudentRosterException("ROLL_TAKEN", String.format(
                        "Roll %s is already used by %s.", e.getKey(), displayName(staying.get(0))));
            }
            throw new StudentRosterException("ROLL_TAKEN", String.format(
                    "Roll %s would be given to more than one student (%s).", e.getKey(),
                    holders.stream().map(this::displayName).collect(Collectors.joining(", "))));
        }

        java.util.Map<String, String> oldToNew = new java.util.HashMap<>();
        for (java.util.Map.Entry<UUID, String> e : moves.entrySet()) {
            String old = byId.get(e.getKey()).getRollNumber();
            if (old != null) oldToNew.put(old, e.getValue());
        }

        // Class-run rows are read by roll (not by student id), so they move by roll, inside this class's runs.
        List<UUID> runIds = classRunIds(schoolId, classId);
        java.util.Set<String> vacated = new java.util.HashSet<>(oldToNew.keySet());
        // Phase 0: a target roll that no moving student is leaving may still hold leftover rows
        // (deleted / renumbered-by-hand students) — park them so the roll is free.
        for (String target : moves.values()) {
            if (!vacated.contains(target)) orphanRunRoll(runIds, target);
        }
        // Phase 1: each moving student's rows → a unique temporary roll (so swaps never collide).
        for (java.util.Map.Entry<UUID, String> e : moves.entrySet()) {
            moveRunRoll(runIds, byId.get(e.getKey()).getRollNumber(), TEMP_ROLL_PREFIX + e.getKey());
        }
        // Phase 2: temporary → final roll.
        for (java.util.Map.Entry<UUID, String> e : moves.entrySet()) {
            moveRunRoll(runIds, TEMP_ROLL_PREFIX + e.getKey(), e.getValue());
            activityEngagementSessionRepository.updateRollNumberForUser(e.getKey(), e.getValue());
        }

        // "Last roll" hint on the class's module runs follows the student.
        for (com.ukti.education.entity.ClassModuleRun run : classModuleRunRepository.findBySchoolIdAndClassId(schoolId, classId)) {
            String last = run.getLastRollNumber();
            if (last != null && oldToNew.containsKey(last)) {
                run.setLastRollNumber(oldToNew.get(last));
                classModuleRunRepository.save(run);
            }
        }

        // Student records (reloaded: the bulk updates above cleared the persistence context).
        for (java.util.Map.Entry<UUID, String> e : moves.entrySet()) {
            User u = userRepository.findById(e.getKey())
                    .orElseThrow(() -> new StudentRosterException("NOT_FOUND", "Student not found."));
            u.setRollNumber(e.getValue());
            userRepository.save(u);
        }
        log.info("Changed {} roll number(s) in class {}: {}", moves.size(), classId, oldToNew);
    }

    private List<UUID> classRunIds(UUID schoolId, UUID classId) {
        return classModuleRunRepository.findBySchoolIdAndClassId(schoolId, classId).stream()
                .map(com.ukti.education.entity.ClassModuleRun::getId)
                .toList();
    }

    /** Move every class-run row on {@code fromRoll} (within these runs) to {@code toRoll}. */
    private void moveRunRoll(List<UUID> runIds, String fromRoll, String toRoll) {
        if (runIds.isEmpty() || fromRoll == null || fromRoll.equals(toRoll)) return;
        studentActivityProgressRepository.moveRoll(runIds, fromRoll, toRoll);
        studentSectionProgressRepository.moveRoll(runIds, fromRoll, toRoll);
    }

    /** Park leftover class-run rows on a roll that no active student holds (each row gets a unique value). */
    private void orphanRunRoll(List<UUID> runIds, String roll) {
        if (runIds.isEmpty() || roll == null) return;
        int a = studentActivityProgressRepository.orphanRoll(runIds, roll);
        int b = studentSectionProgressRepository.orphanRoll(runIds, roll);
        if (a + b > 0) log.info("Parked {} leftover class-run row(s) that were on roll {}", a + b, roll);
    }

    private void requireClassInSchool(UUID schoolId, UUID classId) {
        Optional<SchoolClass> cls = schoolClassRepository.findById(classId);
        if (cls.isEmpty() || !schoolId.equals(cls.get().getSchoolId())) {
            throw new StudentRosterException("NOT_FOUND", "Class not found in this school.");
        }
    }

    private User loadStudent(UUID schoolId, UUID classId, String studentId, String userType) {
        UUID id = parseStudentId(studentId);
        User u = userRepository.findById(id).orElse(null);
        if (u == null || !schoolId.equals(u.getSchoolUuid()) || !classId.equals(u.getClassId())
                || !userType.equals(u.getUserType())) {
            throw new StudentRosterException("NOT_FOUND", USER_TYPE_STUDENT_ARCHIVED.equals(userType)
                    ? "Archived student not found in this class."
                    : "Student not found in this class.");
        }
        return u;
    }

    private UUID parseStudentId(String studentId) {
        try {
            return UUID.fromString(studentId == null ? "" : studentId.trim());
        } catch (IllegalArgumentException e) {
            throw new StudentRosterException("NOT_FOUND", "Student not found.");
        }
    }

    private String normalizeRoll(String raw) {
        String roll = raw == null ? "" : raw.trim();
        if (roll.isEmpty()) {
            throw new StudentRosterException("BAD_REQUEST", "Roll number can't be empty.");
        }
        if (roll.length() > 20) {
            throw new StudentRosterException("BAD_REQUEST", "Roll number must be at most 20 characters.");
        }
        if (roll.contains(":")) {
            throw new StudentRosterException("BAD_REQUEST", "Roll number can't contain ':'.");
        }
        return roll;
    }

    private String displayName(User u) {
        String name = u.getDisplayName();
        return name != null && !name.isBlank() ? name.trim() : "roll " + u.getRollNumber();
    }

    /**
     * Get progress overview for school admin dashboard.
     * Returns admin's progress + all students' progress by class in one call.
     * When classIdsToInclude is not null (teacher), only includes those classes.
     */
    public SchoolProgressOverviewResponse getProgressOverview(UUID schoolId, UUID adminUserId, Integer totalActivities, Set<UUID> classIdsToInclude) {
        int total = totalActivities != null && totalActivities > 0 ? totalActivities : 0;

        long adminCompleted = adminUserId != null ? activityLogicalCompletionService.countLogicalCompletedActivities(adminUserId) : 0;
        List<SchoolProgressOverviewResponse.UnitProgressSummary> adminUnits = adminUserId != null ? getUnitProgressForUser(adminUserId) : List.of();
        int adminPercent = total > 0 ? Math.min(100, (int) Math.round(100.0 * adminCompleted / total)) : 0;

        SchoolProgressOverviewResponse.AdminProgressSummary adminProgress = SchoolProgressOverviewResponse.AdminProgressSummary.builder()
                .completedCount((int) adminCompleted)
                .totalCount(total)
                .percent(adminPercent)
                .units(adminUnits)
                .build();

        List<SchoolClass> classes = schoolClassRepository.findBySchoolIdOrderByName(schoolId);
        if (classIdsToInclude != null && !classIdsToInclude.isEmpty()) {
            classes = classes.stream().filter(c -> classIdsToInclude.contains(c.getId())).toList();
        }
        List<SchoolProgressOverviewResponse.ClassProgressSummary> classSummaries = new ArrayList<>();

        for (SchoolClass c : classes) {
            List<User> students = userRepository.findBySchoolUuidAndClassIdAndUserTypeOrderByRollNumber(schoolId, c.getId(), USER_TYPE_STUDENT);
            List<SchoolProgressOverviewResponse.StudentProgressSummary> studentSummaries = new ArrayList<>();

            for (User s : students) {
                int completed = activityLogicalCompletionService.countLogicalCompletedActivities(s.getId());
                int percent = total > 0 ? Math.min(100, (int) Math.round(100.0 * completed / total)) : 0;
                studentSummaries.add(SchoolProgressOverviewResponse.StudentProgressSummary.builder()
                        .studentId(s.getId().toString())
                        .rollNumber(s.getRollNumber())
                        .name(s.getDisplayName())
                        .completedCount((int) completed)
                        .totalCount(total)
                        .percent(percent)
                        .build());
            }

            classSummaries.add(SchoolProgressOverviewResponse.ClassProgressSummary.builder()
                    .classId(c.getId().toString())
                    .className(c.getName())
                    .students(studentSummaries)
                    .build());
        }

        return SchoolProgressOverviewResponse.builder()
                .adminProgress(adminProgress)
                .classes(classSummaries)
                .build();
    }

    private List<SchoolProgressOverviewResponse.UnitProgressSummary> getUnitProgressForUser(UUID userId) {
        List<com.ukti.education.entity.UserActivityProgress> all = userActivityProgressRepository.findByUserIdOrderByCompletedAtDesc(userId);
        Map<String, Long> byUnit = all.stream()
                .collect(Collectors.groupingBy(com.ukti.education.entity.UserActivityProgress::getUnitSlug, Collectors.counting()));
        return byUnit.entrySet().stream()
                .map(e -> SchoolProgressOverviewResponse.UnitProgressSummary.builder()
                        .unitId(e.getKey())
                        .completedCount(e.getValue().intValue())
                        .totalCount(0)
                        .build())
                .collect(Collectors.toList());
    }
}
