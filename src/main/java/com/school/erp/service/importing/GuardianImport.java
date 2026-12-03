package com.school.erp.service.importing;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static com.school.erp.service.importing.ImportReview.*;

@Component
@RequiredArgsConstructor
class GuardianImport {
    private final JdbcTemplate jdbc;

    private record Guardian(long id, String sourceId, String name, String phone, String email) {}
    private record Student(long id, String admissionNo) {}
    private record LinkKey(String guardianKey, long studentId) {}
    private record Link(String relationship, boolean primary) {}
    private record LinkInsert(LinkKey key, Long guardianId, String relationship, boolean primary) {}

    SchoolImportService.Plan plan(long schoolId, List<Map<String, String>> rows, String digest) {
        var students = jdbc.query("SELECT id, admission_no FROM student WHERE school_id = ?",
                (rs, n) -> new Student(rs.getLong(1), rs.getString(2)), schoolId).stream()
                .collect(Collectors.groupingBy(item -> key(item.admissionNo())));
        Map<String, Guardian> existing = jdbc.query("""
                SELECT id, source_guardian_id, name, phone, email FROM school_guardians WHERE school_id = ?
                """, (rs, n) -> new Guardian(rs.getLong(1), rs.getString(2), rs.getString(3),
                rs.getString(4), rs.getString(5)), schoolId).stream()
                .collect(Collectors.toMap(item -> key(item.sourceId()), item -> item));
        var links = new HashMap<LinkKey, Link>();
        var primaryStudents = new HashSet<Long>();
        jdbc.query("""
                SELECT g.source_guardian_id, l.student_id, l.relationship, l.is_primary
                FROM school_guardian_students l
                JOIN school_guardians g ON g.id = l.guardian_id AND g.school_id = l.school_id
                WHERE l.school_id = ?
                """, rs -> {
            boolean primary = rs.getBoolean(4);
            long studentId = rs.getLong(2);
            links.put(new LinkKey(key(rs.getString(1)), studentId), new Link(rs.getString(3), primary));
            if (primary) {
                primaryStudents.add(studentId);
            }
        }, schoolId);

        var report = new ImportReview(digest);
        var seen = new HashMap<String, Guardian>();
        var seenLinks = new HashSet<LinkKey>();
        var newGuardians = new ArrayList<Guardian>();
        var newLinks = new ArrayList<LinkInsert>();
        for (var row : rows) {
            try {
                String source = field(row, "source_guardian_id", 255, true);
                String guardianKey = key(source);
                String name = field(row, "guardian_name", 255, true);
                String phone = field(row, "phone", 20, false);
                String email = SchoolMasterImport.email(row);
                String admission = field(row, "student_admission_no", 255, true);
                String relationship = field(row, "relationship", 50, true);
                boolean primary = primary(row);
                var targets = students.getOrDefault(key(admission), List.of());
                if (targets.size() != 1) {
                    throw new Invalid("student_admission_no", "Choose an existing, unambiguous student in this school.");
                }
                long studentId = targets.get(0).id();
                var input = new Guardian(0, guardianKey, name, phone, email);
                var previous = seen.putIfAbsent(guardianKey, input);
                if (previous != null && !previous.equals(input)) {
                    throw new Invalid("source_guardian_id", "Rows for this guardian must have matching profile details.");
                }
                var current = existing.get(guardianKey);
                if (current != null && (!name.equals(current.name()) || !optional(phone, current.phone())
                        || !optional(email, current.email()))) {
                    throw new Invalid("source_guardian_id", "Existing guardian details conflict.");
                }
                var linkKey = new LinkKey(guardianKey, studentId);
                if (!seenLinks.add(linkKey)) {
                    throw new Invalid("student_admission_no", "This guardian and student pair is repeated in the file.");
                }
                var existingLink = links.get(linkKey);
                var resolution = List.of(current == null ? 0L : current.id(), studentId);
                if (existingLink != null) {
                    if (!existingLink.relationship().equals(relationship) || existingLink.primary() != primary) {
                        throw new Invalid("relationship", "Existing student link conflicts.");
                    }
                    report.match(row, "Guardian profile and student link already match.", resolution);
                    continue;
                }
                if (primary && !primaryStudents.add(studentId)) {
                    throw new Invalid("is_primary", "This student already has a primary imported guardian.");
                }
                boolean createsGuardian = current == null && previous == null;
                if (createsGuardian) {
                    newGuardians.add(new Guardian(0, source, name, phone, email));
                }
                newLinks.add(new LinkInsert(linkKey, current == null ? null : current.id(), relationship, primary));
                report.create(row, createsGuardian ? "Create guardian profile and student link." : "Create student link.",
                        resolution, createsGuardian ? new String[]{"guardianProfiles", "guardianLinks"} : new String[]{"guardianLinks"});
            } catch (Invalid error) {
                report.block(row, error);
            }
        }
        return report.build(() -> apply(schoolId, newGuardians, newLinks));
    }

    private void apply(long schoolId, List<Guardian> guardians, List<LinkInsert> links) {
        jdbc.batchUpdate("""
                INSERT INTO school_guardians (school_id, source_guardian_id, name, phone, email)
                VALUES (?, ?, ?, NULLIF(?, ''), NULLIF(?, ''))
                """, guardians, 200, (statement, item) -> {
            statement.setLong(1, schoolId);
            statement.setString(2, item.sourceId());
            statement.setString(3, item.name());
            statement.setString(4, item.phone());
            statement.setString(5, item.email());
        });
        var guardianIds = new HashMap<String, Long>();
        if (!guardians.isEmpty()) {
            jdbc.query("SELECT id, source_guardian_id FROM school_guardians WHERE school_id = ?", rs -> {
                guardianIds.put(key(rs.getString(2)), rs.getLong(1));
            }, schoolId);
        }
        jdbc.batchUpdate("""
                INSERT INTO school_guardian_students (school_id, guardian_id, student_id, relationship, is_primary)
                VALUES (?, ?, ?, ?, ?)
                """, links, 200, (statement, item) -> {
            statement.setLong(1, schoolId);
            statement.setLong(2, item.guardianId() == null ? guardianIds.get(item.key().guardianKey()) : item.guardianId());
            statement.setLong(3, item.key().studentId());
            statement.setString(4, item.relationship());
            statement.setBoolean(5, item.primary());
        });
    }

    private boolean primary(Map<String, String> row) {
        return switch (key(row.get("is_primary"))) {
            case "true" -> true;
            case "", "false" -> false;
            default -> throw new Invalid("is_primary", "Enter true or false, or leave blank for false.");
        };
    }
}
