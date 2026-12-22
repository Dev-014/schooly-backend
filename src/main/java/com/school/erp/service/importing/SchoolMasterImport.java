package com.school.erp.service.importing;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import static com.school.erp.service.importing.ImportReview.*;

@Component
@RequiredArgsConstructor
class SchoolMasterImport {
    private final JdbcTemplate jdbc;
    private final com.school.erp.service.academic.AcademicService academics;
    private final NumberSequence numbers;

    private record Grade(long id, String name, Integer grade) {}
    private record SectionKey(String grade, String name) {}
    private record Section(long id, String room, Integer capacity) {}
    private record SectionInsert(String classKey, Long classId, String name, String room, int capacity) {}
    private record HrReference(long id, String name, Long departmentId) {}
    private record Staff(String first, String last, Long departmentId, Long designationId,
                         LocalDate joining, String phone, String email, String status) {}

    SchoolImportService.Plan classes(long schoolId, List<Map<String, String>> rows, String digest) {
        var schoolClasses = jdbc.query("SELECT id, name, grade FROM class WHERE school_id = ?",
                (rs, n) -> new Grade(rs.getLong(1), rs.getString(2), rs.getObject(3, Integer.class)), schoolId)
                .stream().collect(Collectors.groupingBy(grade -> key(grade.name())));
        var sections = new HashMap<SectionKey, Section>();
        jdbc.query("""
                SELECT c.name, s.name, s.id, s.room_number, s.capacity
                FROM sections s JOIN class c ON c.id = s.class_id AND c.school_id = s.school_id
                WHERE s.school_id = ?
                """, rs -> {
            sections.put(new SectionKey(key(rs.getString(1)), key(rs.getString(2))),
                    new Section(rs.getLong(3), rs.getString(4), rs.getObject(5, Integer.class)));
        }, schoolId);

        var report = new ImportReview(digest);
        var seenClasses = new HashMap<String, Grade>();
        var seenSections = new HashSet<SectionKey>();
        var classOnly = new HashSet<String>();
        var newClasses = new ArrayList<Grade>();
        var newSections = new ArrayList<SectionInsert>();
        for (var row : rows) {
            try {
                String name = field(row, "class_name", 255, true);
                String classKey = key(name);
                Integer grade = number(row, "grade", 0);
                String section = field(row, "section_name", 50, false);
                String room = field(row, "room_number", 50, false);
                Integer capacity = number(row, "capacity", 1);
                if (section.isEmpty() && (!room.isEmpty() || capacity != null)) {
                    throw new Invalid("section_name", "Enter a section name for room or capacity details.");
                }
                var candidates = schoolClasses.getOrDefault(classKey, List.of());
                Grade current = candidates.size() == 1 ? candidates.get(0) : null;
                if (candidates.size() > 1 || (current != null && grade != null && !grade.equals(current.grade()))) {
                    throw new Invalid("class_name", "Existing class conflicts. Review it in Academic Setup.");
                }
                var input = new Grade(0, name, grade);
                Grade prior = seenClasses.putIfAbsent(classKey, input);
                if (prior != null && !prior.equals(input)) {
                    throw new Invalid("class_name", "Rows for the same class must have matching class details.");
                }
                var sectionKey = new SectionKey(classKey, key(section));
                if (section.isEmpty() ? !classOnly.add(classKey) : !seenSections.add(sectionKey)) {
                    throw new Invalid("section_name", "This class-only or section row is repeated in the file.");
                }
                Section existing = sections.get(sectionKey);
                if (existing != null && (!optional(room, existing.room())
                        || (capacity != null && !capacity.equals(existing.capacity())))) {
                    throw new Invalid("section_name", "Existing section conflicts. Review it in Academic Setup.");
                }
                boolean createsClass = current == null && prior == null;
                boolean createsSection = !section.isEmpty() && existing == null;
                if (!createsClass && !createsSection) {
                    report.match(row, "Class or section is already covered.", List.of(current == null ? 0L : current.id(),
                            existing == null ? 0L : existing.id()));
                    continue;
                }
                if (createsClass) {
                    newClasses.add(input);
                }
                if (createsSection) {
                    newSections.add(new SectionInsert(classKey, current == null ? null : current.id(),
                            section, room, capacity == null ? 40 : capacity));
                }
                report.create(row, createsClass && createsSection ? "Create class and section."
                                : createsClass ? "Create class." : "Create section.",
                        current == null ? 0L : current.id(),
                        createsClass && createsSection ? new String[]{"classes", "sections"}
                                : new String[]{createsClass ? "classes" : "sections"});
            } catch (Invalid error) {
                report.block(row, error);
            }
        }
        return report.build(() -> applyClasses(schoolId, newClasses, newSections));
    }

    private void applyClasses(long schoolId, List<Grade> classes, List<SectionInsert> sections) {
        jdbc.batchUpdate("INSERT INTO class (school_id, name, grade) VALUES (?, ?, ?)",
                classes, 200, (statement, item) -> {
                    statement.setLong(1, schoolId);
                    statement.setString(2, item.name());
                    statement.setObject(3, item.grade());
                });
        var classIds = new HashMap<String, Long>();
        if (!classes.isEmpty() && !sections.isEmpty()) {
            jdbc.query("SELECT id, name FROM class WHERE school_id = ?", rs -> {
                classIds.put(key(rs.getString(2)), rs.getLong(1));
            }, schoolId);
        }
        jdbc.batchUpdate("""
                INSERT INTO sections (school_id, class_id, name, room_number, capacity)
                VALUES (?, ?, ?, NULLIF(?, ''), ?)
                """, sections, 200, (statement, item) -> {
            statement.setLong(1, schoolId);
            statement.setLong(2, item.classId() == null ? classIds.get(item.classKey()) : item.classId());
            statement.setString(3, item.name());
            statement.setString(4, item.room());
            statement.setInt(5, item.capacity());
        });
    }

    SchoolImportService.Plan staff(long schoolId, List<Map<String, String>> rows, String digest) {
        return staff(schoolId, null, rows, digest);
    }

    SchoolImportService.Plan staff(long schoolId, String targetRoleId, List<Map<String, String>> rows, String digest) {
        String normalizedRoleId = (targetRoleId == null || targetRoleId.isBlank()) ? null : targetRoleId.strip();
        String targetRoleName = null;
        if (normalizedRoleId != null) {
            var matchedRoles = jdbc.queryForList("""
                    SELECT name FROM roles
                    WHERE id = ? AND is_active = true
                      AND (school_id IS NULL OR school_id = ?)
                      AND upper(archetype) IN ('STAFF', 'SCHOOL_ADMIN')
                    """, String.class, normalizedRoleId, schoolId);
            if (matchedRoles.size() != 1) {
                throw new com.school.erp.exception.BadRequestException(
                        "Selected role is not active or not valid for staff imports in this school.");
            }
            targetRoleName = matchedRoles.get(0);
        }
        var departments = jdbc.query("""
                SELECT id, name FROM school_departments WHERE school_id = ? AND upper(status) = 'ACTIVE'
                """, (rs, n) -> new HrReference(rs.getLong(1), rs.getString(2), null), schoolId);
        var designations = jdbc.query("""
                SELECT id, name, department_id FROM school_designations WHERE school_id = ? AND upper(status) = 'ACTIVE'
                """, (rs, n) -> new HrReference(rs.getLong(1), rs.getString(2), rs.getObject(3, Long.class)), schoolId);
        Map<String, Staff> existing = new HashMap<>();
        jdbc.query("""
                SELECT staff_code, first_name, last_name, department_id, designation_id, joining_date, phone, email, status
                FROM staff WHERE school_id = ? AND staff_code IS NOT NULL
                """, rs -> {
            existing.put(key(rs.getString(1)), new Staff(rs.getString(2), rs.getString(3), rs.getObject(4, Long.class),
                    rs.getObject(5, Long.class), rs.getObject(6, LocalDate.class), rs.getString(7), rs.getString(8),
                    rs.getString(9)));
        }, schoolId);

        var knownPhones = new HashSet<String>();
        var knownEmails = new HashSet<String>();
        jdbc.query("SELECT phone, email FROM staff WHERE school_id = ?", rs -> {
            if (rs.getString(1) != null && !rs.getString(1).isBlank()) knownPhones.add(key(rs.getString(1)));
            if (rs.getString(2) != null && !rs.getString(2).isBlank()) knownEmails.add(key(rs.getString(2)));
        }, schoolId);
        var report = new ImportReview(normalizedRoleId == null ? digest : digest + "|role:" + normalizedRoleId);
        var seen = new HashSet<String>();
        var inserts = new ArrayList<Object[]>();
        for (var row : rows) {
            try {
                String code = field(row, "staff_code", 255, false);
                if (!code.isEmpty() && !seen.add(key(code))) {
                    throw new Invalid("staff_code", "Staff code is repeated in the file.");
                }
                String first = field(row, "first_name", 100, true);
                String last = field(row, "last_name", 100, false);
                String phone = field(row, "phone", 20, false);
                String email = email(row);
                if (normalizedRoleId != null && phone.isEmpty()) {
                    throw new Invalid("phone", "Phone number is required when assigning a role during staff import.");
                }
                if (code.isEmpty()) {
                    // No code to match on, so a phone or email is needed to detect re-uploads of the same person.
                    if (phone.isEmpty() && email.isEmpty()) {
                        throw new Invalid("phone", "Enter a phone or email when the staff code is blank.");
                    }
                }
                LocalDate joining = date(row, "joining_date");
                var department = reference(row, "department", departments);
                var designationOptions = designations.stream()
                        .filter(item -> item.departmentId() == null || (department != null
                                && item.departmentId().equals(department.id()))).toList();
                var designation = reference(row, "designation", designationOptions);
                Long departmentId = department == null ? null : department.id();
                Long designationId = designation == null ? null : designation.id();
                var resolution = java.util.Arrays.asList(departmentId, designationId, normalizedRoleId);
                Staff prior = code.isEmpty() ? null : existing.get(key(code));
                if (prior == null) {
                    // A new profile must not reuse another staff member's phone or email, with or without a code.
                    boolean phoneTaken = !phone.isEmpty() && (knownPhones.contains(key(phone)) || !seen.add("phone:" + key(phone)));
                    boolean emailTaken = !email.isEmpty() && (knownEmails.contains(key(email)) || !seen.add("email:" + key(email)));
                    if (phoneTaken || emailTaken) {
                        throw new Invalid(phoneTaken ? "phone" : "email", code.isEmpty()
                                ? "A staff profile with this phone or email already exists or is repeated in the file. Enter its staff code to match it."
                                : "This phone or email already belongs to another staff profile or is repeated in the file.");
                    }
                }
                if (prior != null) {
                    if (!"ACTIVE".equalsIgnoreCase(prior.status()) || !Objects.equals(first, prior.first())
                            || !optional(last, prior.last()) || !optional(phone, prior.phone()) || !optional(email, prior.email())
                            || (departmentId != null && !departmentId.equals(prior.departmentId()))
                            || (designationId != null && !designationId.equals(prior.designationId()))
                            || (joining != null && !joining.equals(prior.joining()))) {
                        throw new Invalid("staff_code", "Existing staff profile conflicts. Review it in Staff Directory.");
                    }
                    report.match(row, "Staff profile already matches.", resolution);
                    continue;
                }
                inserts.add(new Object[]{schoolId, code, first, last, departmentId, designationId,
                        department == null ? null : department.name(), designation == null ? null : designation.name(),
                        joining, phone, email});
                String createMessage = code.isEmpty()
                        ? (targetRoleName != null
                                ? "Create staff profile with role " + targetRoleName + " and an automatic staff code."
                                : "Create staff profile with an automatic staff code.")
                        : (targetRoleName != null
                                ? "Create staff profile with role " + targetRoleName + "."
                                : "Create staff profile.");
                report.create(row, createMessage, resolution, "staffProfiles");
            } catch (Invalid error) {
                report.block(row, error);
            }
        }
        return report.build(() -> {
            var taken = new HashSet<String>(existing.keySet());
            inserts.forEach(values -> { if (values[1] != null && !((String) values[1]).isEmpty()) taken.add(key((String) values[1])); });
            var generated = numbers.allocate(schoolId, NumberSequence.STAFF,
                    (int) inserts.stream().filter(values -> values[1] == null || ((String) values[1]).isEmpty()).count(), taken);
            var next = generated.iterator();
            for (var values : inserts) {
                if (values[1] == null || ((String) values[1]).isEmpty()) values[1] = next.next();
            }
            jdbc.batchUpdate("""
                INSERT INTO staff (school_id, staff_code, first_name, last_name, department_id, designation_id,
                    department, designation, joining_date, phone, email, status)
                VALUES (?, ?, ?, NULLIF(?, ''), ?, ?, ?, ?, ?, NULLIF(?, ''), NULLIF(?, ''), 'ACTIVE')
                """, inserts, 200, (statement, values) -> {
            for (int index = 0; index < values.length; index++) {
                statement.setObject(index + 1, values[index]);
            }
            });
            if (normalizedRoleId != null) {
                assignRoleToImportedStaff(schoolId, normalizedRoleId, inserts);
            }
        });
    }

    private void assignRoleToImportedStaff(long schoolId, String roleId, List<Object[]> inserts) {
        for (var values : inserts) {
            String staffCode = (String) values[1];
            String firstName = (String) values[2];
            String lastName = (String) values[3];
            String phone = (String) values[9];
            String email = (String) values[10];
            if (phone == null || phone.isBlank()) {
                continue;
            }
            String fullName = (blank(firstName) + " " + blank(lastName)).strip();
            var existingUsers = jdbc.queryForList("SELECT id FROM users WHERE phone = ?", Long.class, phone);
            Long userId = existingUsers.isEmpty()
                    ? jdbc.queryForObject("""
                            INSERT INTO users (phone, name, email, status)
                            VALUES (?, NULLIF(?, ''), NULLIF(?, ''), 'ACTIVE')
                            RETURNING id
                            """, Long.class, phone, fullName, blank(email))
                    : existingUsers.get(0);
            jdbc.update("""
                    UPDATE staff SET user_id = ?
                    WHERE school_id = ? AND lower(trim(staff_code)) = lower(trim(?))
                    """, userId, schoolId, staffCode);
            jdbc.update("""
                    INSERT INTO user_role_mappings (school_id, user_id, role_id, is_active)
                    SELECT ?, ?, ?, true
                    WHERE NOT EXISTS (
                        SELECT 1 FROM user_role_mappings
                        WHERE school_id = ? AND user_id = ? AND role_id = ? AND is_active = true
                    )
                    """, schoolId, userId, roleId, schoolId, userId, roleId);
        }
    }

    SchoolImportService.Plan subjects(long schoolId, List<Map<String, String>> rows, String digest) {
        record Subject(long id, String name, String type, Integer credits, String gradeLevel, String status) {}
        var existing = jdbc.query("SELECT id, name, type, credits, grade_level, status FROM subjects WHERE school_id = ?",
                (rs, n) -> new Subject(rs.getLong(1), rs.getString(2), rs.getString(3),
                        rs.getObject(4, Integer.class), rs.getString(5), rs.getString(6)), schoolId).stream()
                .collect(Collectors.groupingBy(subject -> key(subject.name())));
        var report = new ImportReview(digest);
        var seen = new HashSet<String>();
        var inserts = new ArrayList<com.school.erp.dto.academic.SubjectRequest>();
        for (var row : rows) {
            try {
                String name = field(row, "subject_name", 100, true);
                if (!seen.add(key(name))) {
                    throw new Invalid("subject_name", "Subject name is repeated in the file.");
                }
                String type = field(row, "type", 50, false);
                if (type.isEmpty()) type = "THEORY";
                type = type.toUpperCase(java.util.Locale.ROOT);
                if (!List.of("THEORY", "PRACTICAL").contains(type)) {
                    throw new Invalid("type", "Choose THEORY or PRACTICAL.");
                }
                Integer credits = number(row, "credits", 0);
                if (credits == null) credits = 3;
                String gradeLevel = field(row, "grade_level", 50, false);
                var matches = existing.getOrDefault(key(name), List.of());
                if (matches.size() > 1) {
                    throw new Invalid("subject_name", "More than one subject has this name. Review the existing subjects.");
                }
                if (!matches.isEmpty()) {
                    var current = matches.get(0);
                    if (!"ACTIVE".equalsIgnoreCase(current.status()) || !type.equalsIgnoreCase(blank(current.type()))
                            || !credits.equals(current.credits()) || !optional(gradeLevel, current.gradeLevel())) {
                        throw new Invalid("subject_name", "Existing subject details conflict. Review Subject Management.");
                    }
                    report.match(row, "Subject already matches.", current.id());
                } else {
                    inserts.add(new com.school.erp.dto.academic.SubjectRequest(schoolId, name, type, credits,
                            gradeLevel.isEmpty() ? null : gradeLevel));
                    report.create(row, "Create subject.", name, "subjects");
                }
            } catch (Invalid error) {
                report.block(row, error);
            }
        }
        return report.build(() -> inserts.forEach(academics::createSubject));
    }

    private HrReference reference(Map<String, String> row, String field, List<HrReference> choices) {
        String value = field(row, field, 100, false);
        if (value.isEmpty()) {
            return null;
        }
        var matches = choices.stream().filter(item -> key(item.name()).equals(key(value))).toList();
        if (matches.size() != 1) {
            throw new Invalid(field, "Choose an existing, active and unambiguous " + field + " in this school.");
        }
        return matches.get(0);
    }

    static String email(Map<String, String> row) {
        String value = field(row, "email", 100, false);
        if (!value.isEmpty() && !value.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) {
            throw new Invalid("email", "Enter a valid email address.");
        }
        return value;
    }
}
