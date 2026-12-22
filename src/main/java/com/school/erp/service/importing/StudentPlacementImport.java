package com.school.erp.service.importing;

import com.school.erp.exception.BadRequestException;
import com.school.erp.service.importing.SchoolImportService.Plan;
import com.school.erp.service.importing.SchoolImportService.Preview;
import com.school.erp.service.importing.SchoolImportService.RowResult;
import com.school.erp.service.superadmin.EntitlementService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
class StudentPlacementImport {
    private final JdbcTemplate jdbc;
    private final EntitlementService entitlements;
    private final NumberSequence numbers;

    private record Placement(long classId, long sectionId) {}
    private record Incoming(String admissionNo, String firstName, String lastName, String gender,
                            LocalDate dateOfBirth, LocalDate admissionDate, Placement placement,
                            String guardianName, String guardianRelation, String guardianPhone,
                            String guardianEmail, String guardianOccupation, Map<String, String> details) {
        Incoming withAdmissionNo(String number) {
            return new Incoming(number, firstName, lastName, gender, dateOfBirth, admissionDate, placement,
                    guardianName, guardianRelation, guardianPhone, guardianEmail, guardianOccupation, details);
        }
    }
    private record Existing(Incoming profile, Long yearId, String status) {}
    private record PossibleIdentity(String first, String last, LocalDate birthDate) {
        static PossibleIdentity of(Incoming value) {
            if (value.dateOfBirth() == null || value.firstName().isBlank() || value.lastName().isBlank()) {
                return null;
            }
            return new PossibleIdentity(SchoolImportCsv.key(value.firstName()), SchoolImportCsv.key(value.lastName()), value.dateOfBirth());
        }
    }

    /** Fallback when a student has no date of birth: same first name, last name and guardian phone. */
    private record PossibleContact(String first, String last, String guardianPhone) {
        static PossibleContact of(Incoming value) {
            if (value.dateOfBirth() != null || value.firstName().isBlank() || value.lastName().isBlank()
                    || value.guardianPhone().isBlank()) {
                return null;
            }
            return new PossibleContact(SchoolImportCsv.key(value.firstName()), SchoolImportCsv.key(value.lastName()),
                    SchoolImportCsv.key(value.guardianPhone()));
        }
    }

    Plan plan(long schoolId, Long yearId, List<Map<String, String>> rows, String sourceDigest) {
        return plan(schoolId, yearId, null, null, rows, sourceDigest);
    }

    Plan plan(long schoolId, Long yearId, Long targetClassId, Long targetSectionId,
              List<Map<String, String>> rows, String sourceDigest) {
        requireActiveYear(schoolId, yearId);
        var placements = placements(schoolId);
        Placement targetPlacement = null;
        if (targetClassId != null || targetSectionId != null) {
            if (targetClassId == null || targetSectionId == null) {
                throw new BadRequestException("Select both a class and a section for class-wise student import.");
            }
            var candidate = new Placement(targetClassId, targetSectionId);
            boolean exists = placements.values().stream().flatMap(List::stream).anyMatch(candidate::equals);
            if (!exists) {
                throw new BadRequestException("Selected class and section do not exist together in this school.");
            }
            targetPlacement = candidate;
        }
        var existing = students(schoolId);
        var seen = new HashSet<String>();
        var possibleIdentities = new HashSet<PossibleIdentity>();
        var possibleContacts = new HashSet<PossibleContact>();
        for (var candidates : existing.values()) {
            for (var candidate : candidates) {
                var identity = PossibleIdentity.of(candidate.profile());
                if (identity != null) {
                    possibleIdentities.add(identity);
                }
                var contact = PossibleContact.of(candidate.profile());
                if (contact != null) {
                    possibleContacts.add(contact);
                }
            }
        }
        var results = new ArrayList<RowResult>();
        var inserts = new ArrayList<Incoming>();
        var updates = new ArrayList<Incoming>();
        var effect = new StringBuilder(sourceDigest).append('|').append(yearId);
        if (targetPlacement != null) {
            effect.append("|target:").append(targetPlacement.classId()).append(':').append(targetPlacement.sectionId());
        }
        int quota = entitlements.getMaxAllowedStudents(schoolId);
        long currentCount = existing.values().stream().mapToLong(List::size).sum();
        int creates = 0;
        int matches = 0;
        int blocked = 0;
        for (var row : rows) {
            long number = Long.parseLong(row.get("_row"));
            try {
                var incoming = incoming(row, placements, targetPlacement);
                String key = SchoolImportCsv.key(incoming.admissionNo());
                if (!key.isEmpty() && !seen.add(key)) {
                    throw new InvalidRow("admission_no", "Admission number is repeated in this file.");
                }
                var candidates = key.isEmpty() ? List.<Existing>of() : existing.getOrDefault(key, List.of());
                if (candidates.isEmpty()) {
                    var identity = PossibleIdentity.of(incoming);
                    if (identity != null && !possibleIdentities.add(identity)) {
                        throw new InvalidRow("admission_no", key.isEmpty() ? "A student with the same name and date of birth already exists or is repeated in this file. Enter the admission number to match it."
                                : "A student with the same name and date of birth has a different admission number. Review the records before importing.");
                    }
                    var contact = PossibleContact.of(incoming);
                    if (contact != null && !possibleContacts.add(contact)) {
                        throw new InvalidRow("admission_no", "A student with the same name and guardian phone already exists or is repeated in this file. Review the records before importing.");
                    }
                    if (quota > 0 && currentCount + creates >= quota) {
                        throw new InvalidRow("admission_no", "Creating this student would exceed the school's student quota.");
                    }
                    creates++;
                    inserts.add(incoming);
                    results.add(new RowResult(number, "CREATE", null, key.isEmpty()
                            ? "Create student and current placement with an automatic admission number."
                            : "Create student and current placement."));
                } else if (candidates.size() == 1 && matches(candidates.get(0), incoming, yearId)) {
                    matches++;
                    results.add(new RowResult(number, "MATCH", null, "Student and current placement already match."));
                } else if (candidates.size() == 1 && !key.isEmpty()) {
                    updates.add(incoming);
                    results.add(new RowResult(number, "UPDATE", null, "Update existing student and current placement."));
                } else {
                    blocked++;
                    throw new InvalidRow("admission_no", "Existing student or placement conflicts. Review it in Student Directory.");
                }
                effect.append('|').append(number).append(':').append(incoming.placement());
            } catch (InvalidRow error) {
                blocked++;
                results.add(new RowResult(number, "BLOCK", error.field, error.getMessage()));
            }
            effect.append(':').append(results.get(results.size() - 1));
        }
        String revision = SchoolImportCsv.digest(effect.toString().getBytes(StandardCharsets.UTF_8));
        return new Plan(new Preview(revision, rows.size(), creates + updates.size(), matches, blocked, Map.of("students", creates + updates.size())), results,
                () -> apply(schoolId, yearId, inserts, updates));
    }

    private void apply(long schoolId, Long yearId, List<Incoming> planned, List<Incoming> updates) {
        if (!planned.isEmpty()) {
            var taken = new HashSet<String>();
            jdbc.query("SELECT admission_no FROM student WHERE school_id = ?",
                    rs -> { taken.add(SchoolImportCsv.key(rs.getString(1))); }, schoolId);
            planned.forEach(student -> taken.add(SchoolImportCsv.key(student.admissionNo())));
            var generated = numbers.allocate(schoolId, NumberSequence.ADMISSION,
                    (int) planned.stream().filter(student -> student.admissionNo().isEmpty()).count(), taken).iterator();
            var inserts = planned.stream()
                    .map(student -> student.admissionNo().isEmpty() ? student.withAdmissionNo(generated.next()) : student).toList();
            jdbc.batchUpdate("""
                    INSERT INTO student (school_id, academic_year_id, class_id, section_id, admission_no,
                        first_name, last_name, name, gender, date_of_birth, admission_date, status,
                        guardian_name, guardian_relation, guardian_phone, guardian_email, guardian_occupation,
                        roll_number, blood_group, religion, nationality, previous_school, address, permanent_address)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, inserts, 200, (statement, student) -> {
                statement.setLong(1, schoolId);
                statement.setLong(2, yearId);
                statement.setLong(3, student.placement().classId());
                statement.setLong(4, student.placement().sectionId());
                statement.setString(5, student.admissionNo());
                statement.setString(6, student.firstName());
                statement.setString(7, student.lastName());
                statement.setString(8, (student.firstName() + " " + student.lastName()).strip());
                statement.setString(9, student.gender());
                statement.setDate(10, student.dateOfBirth() == null ? null : Date.valueOf(student.dateOfBirth()));
                statement.setDate(11, student.admissionDate() == null ? null : Date.valueOf(student.admissionDate()));
                statement.setString(12, student.guardianName());
                statement.setString(13, student.guardianRelation());
                statement.setString(14, student.guardianPhone());
                statement.setString(15, student.guardianEmail());
                statement.setString(16, student.guardianOccupation());
                statement.setString(17, student.details().get("roll_number"));
                statement.setString(18, student.details().get("blood_group"));
                statement.setString(19, student.details().get("religion"));
                statement.setString(20, student.details().get("nationality"));
                statement.setString(21, student.details().get("previous_school"));
                statement.setString(22, student.details().get("address"));
                statement.setString(23, student.details().get("permanent_address"));
            });
        }
        if (!updates.isEmpty()) {
            jdbc.batchUpdate("""
                    UPDATE student SET
                        class_id = ?,
                        section_id = ?,
                        academic_year_id = ?,
                        first_name = COALESCE(NULLIF(?, ''), first_name),
                        last_name = COALESCE(NULLIF(?, ''), last_name),
                        name = COALESCE(NULLIF(?, ''), name),
                        gender = COALESCE(NULLIF(?, ''), gender),
                        date_of_birth = COALESCE(?, date_of_birth),
                        admission_date = COALESCE(?, admission_date),
                        guardian_name = COALESCE(NULLIF(?, ''), guardian_name),
                        guardian_relation = COALESCE(NULLIF(?, ''), guardian_relation),
                        guardian_phone = COALESCE(NULLIF(?, ''), guardian_phone),
                        guardian_email = COALESCE(NULLIF(?, ''), guardian_email),
                        guardian_occupation = COALESCE(NULLIF(?, ''), guardian_occupation),
                        roll_number = COALESCE(NULLIF(?, ''), roll_number),
                        blood_group = COALESCE(NULLIF(?, ''), blood_group),
                        religion = COALESCE(NULLIF(?, ''), religion),
                        nationality = COALESCE(NULLIF(?, ''), nationality),
                        previous_school = COALESCE(NULLIF(?, ''), previous_school),
                        address = COALESCE(NULLIF(?, ''), address),
                        permanent_address = COALESCE(NULLIF(?, ''), permanent_address)
                    WHERE school_id = ? AND lower(trim(admission_no)) = lower(trim(?))
                    """, updates, 200, (statement, student) -> {
                statement.setLong(1, student.placement().classId());
                statement.setLong(2, student.placement().sectionId());
                statement.setLong(3, yearId);
                statement.setString(4, student.firstName());
                statement.setString(5, student.lastName());
                statement.setString(6, (student.firstName() + " " + student.lastName()).strip());
                statement.setString(7, student.gender());
                statement.setDate(8, student.dateOfBirth() == null ? null : Date.valueOf(student.dateOfBirth()));
                statement.setDate(9, student.admissionDate() == null ? null : Date.valueOf(student.admissionDate()));
                statement.setString(10, student.guardianName());
                statement.setString(11, student.guardianRelation());
                statement.setString(12, student.guardianPhone());
                statement.setString(13, student.guardianEmail());
                statement.setString(14, student.guardianOccupation());
                statement.setString(15, student.details().get("roll_number"));
                statement.setString(16, student.details().get("blood_group"));
                statement.setString(17, student.details().get("religion"));
                statement.setString(18, student.details().get("nationality"));
                statement.setString(19, student.details().get("previous_school"));
                statement.setString(20, student.details().get("address"));
                statement.setString(21, student.details().get("permanent_address"));
                statement.setLong(22, schoolId);
                statement.setString(23, student.admissionNo());
            });
        }
    }

    private void requireActiveYear(long schoolId, Long yearId) {
        var active = jdbc.queryForList("""
                SELECT id FROM academic_years WHERE school_id = ? AND upper(status) = 'ACTIVE'
                """, Long.class, schoolId);
        if (active.size() != 1 || !active.get(0).equals(yearId)) {
            throw new BadRequestException("Select the school's active academic year before importing students.");
        }
    }

    private Map<List<String>, List<Placement>> placements(long schoolId) {
        Map<List<String>, List<Placement>> entries = new HashMap<>();
        jdbc.query("""
                SELECT c.name AS class_name, s.name AS section_name, c.id AS class_id, s.id AS section_id
                FROM sections s JOIN class c ON c.id = s.class_id AND c.school_id = s.school_id
                WHERE s.school_id = ?
                """, rs -> {
            var key = List.of(SchoolImportCsv.key(rs.getString("class_name")), SchoolImportCsv.key(rs.getString("section_name")));
            var placement = new Placement(rs.getLong("class_id"), rs.getLong("section_id"));
            entries.computeIfAbsent(key, unused -> new ArrayList<>()).add(placement);
        }, schoolId);
        return entries;
    }

    private Map<String, List<Existing>> students(long schoolId) {
        Map<String, List<Existing>> entries = new HashMap<>();
        jdbc.query("""
                SELECT admission_no, first_name, last_name, gender, date_of_birth, admission_date,
                    class_id, section_id, academic_year_id, status, guardian_name, guardian_relation,
                    guardian_phone, guardian_email, guardian_occupation, roll_number, blood_group, religion,
                    nationality, previous_school, address, permanent_address FROM student WHERE school_id = ?
                """, rs -> {
            var student = new Incoming(rs.getString("admission_no"), blank(rs.getString("first_name")),
                    blank(rs.getString("last_name")), blank(rs.getString("gender")),
                    rs.getObject("date_of_birth", LocalDate.class), rs.getObject("admission_date", LocalDate.class),
                    new Placement(rs.getLong("class_id"), rs.getLong("section_id")),
                    blank(rs.getString("guardian_name")), blank(rs.getString("guardian_relation")),
                    blank(rs.getString("guardian_phone")), blank(rs.getString("guardian_email")),
                    blank(rs.getString("guardian_occupation")), Map.of(
                    "roll_number", blank(rs.getString("roll_number")), "blood_group", blank(rs.getString("blood_group")),
                    "religion", blank(rs.getString("religion")), "nationality", blank(rs.getString("nationality")),
                    "previous_school", blank(rs.getString("previous_school")), "address", blank(rs.getString("address")),
                    "permanent_address", blank(rs.getString("permanent_address"))));
            var existing = new Existing(student, rs.getObject("academic_year_id", Long.class), rs.getString("status"));
            entries.computeIfAbsent(SchoolImportCsv.key(student.admissionNo()), unused -> new ArrayList<>()).add(existing);
        }, schoolId);
        return entries;
    }

    private Incoming incoming(Map<String, String> row, Map<List<String>, List<Placement>> placements, Placement targetPlacement) {
        if (row.get("first_name").isBlank()) {
            throw new InvalidRow("first_name", "This field is required.");
        }
        if (row.get("admission_no").isBlank()) {
            // No admission number to match on: name and date of birth detect re-uploads of the same student.
            for (String field : List.of("last_name", "date_of_birth")) {
                if (row.get(field).isBlank()) {
                    throw new InvalidRow(field, "Required when the admission number is blank.");
                }
            }
        }
        if (row.get("admission_no").length() > 255) {
            throw new InvalidRow("admission_no", "Value exceeds the allowed length.");
        }
        for (var limit : Map.of("first_name", 100, "last_name", 100, "gender", 20).entrySet()) {
            if (row.get(limit.getKey()).length() > limit.getValue()) {
                throw new InvalidRow(limit.getKey(), "Value exceeds the allowed length.");
            }
        }
        String className = row.getOrDefault("class_name", "");
        String sectionName = row.getOrDefault("section_name", "");
        Placement resolvedPlacement;
        if (targetPlacement != null) {
            if (className.isBlank() && sectionName.isBlank()) {
                resolvedPlacement = targetPlacement;
            } else if (className.isBlank() || sectionName.isBlank()) {
                throw new InvalidRow("section_name",
                        "Leave both class_name and section_name blank to use the selected class and section, or provide both matching values.");
            } else {
                var key = List.of(SchoolImportCsv.key(className), SchoolImportCsv.key(sectionName));
                var candidates = placements.getOrDefault(key, List.of());
                if (candidates.size() != 1) {
                    throw new InvalidRow("section_name", "Choose an existing, unambiguous class and section in this school.");
                }
                if (!candidates.get(0).equals(targetPlacement)) {
                    throw new InvalidRow("section_name",
                            "Row class and section do not match the selected upload target. Leave blank to import into the selected class and section.");
                }
                resolvedPlacement = targetPlacement;
            }
        } else {
            for (String field : List.of("class_name", "section_name")) {
                if (row.getOrDefault(field, "").isBlank()) {
                    throw new InvalidRow(field, "This field is required.");
                }
            }
            var key = List.of(SchoolImportCsv.key(className), SchoolImportCsv.key(sectionName));
            var candidates = placements.getOrDefault(key, List.of());
            if (candidates.size() != 1) {
                throw new InvalidRow("section_name", "Choose an existing, unambiguous class and section in this school.");
            }
            resolvedPlacement = candidates.get(0);
        }
        String guardianName = row.getOrDefault("guardian_name", "");
        String guardianRelation = row.getOrDefault("guardian_relation", "");
        String guardianPhone = row.getOrDefault("guardian_phone", "");
        String guardianEmail = row.getOrDefault("guardian_email", "");
        String guardianOccupation = row.getOrDefault("guardian_occupation", "");
        for (var limit : Map.of("guardian_name", 100, "guardian_relation", 50, "guardian_phone", 20,
                "guardian_email", 100, "guardian_occupation", 100).entrySet()) {
            if (row.getOrDefault(limit.getKey(), "").length() > limit.getValue()) {
                throw new InvalidRow(limit.getKey(), "Value exceeds the allowed length.");
            }
        }
        if (guardianName.isEmpty() && (!guardianRelation.isEmpty() || !guardianPhone.isEmpty()
                || !guardianEmail.isEmpty() || !guardianOccupation.isEmpty())) {
            throw new InvalidRow("guardian_name", "Enter a guardian name when providing guardian details.");
        }
        if (!guardianEmail.isEmpty() && !guardianEmail.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) {
            throw new InvalidRow("guardian_email", "Enter a valid email address.");
        }
        Map<String, String> details = new HashMap<>();
        for (var limit : Map.of("roll_number", 255, "blood_group", 10, "religion", 50, "nationality", 50,
                "previous_school", 200, "address", 255, "permanent_address", 255).entrySet()) {
            String value = row.getOrDefault(limit.getKey(), "");
            if (value.length() > limit.getValue()) {
                throw new InvalidRow(limit.getKey(), "Value exceeds the allowed length.");
            }
            details.put(limit.getKey(), value);
        }
        return new Incoming(row.get("admission_no"), row.get("first_name"), row.get("last_name"),
                normalizeGender(row.get("gender")), date(row, "date_of_birth"), date(row, "admission_date"), resolvedPlacement,
                guardianName, guardianRelation, guardianPhone, guardianEmail, guardianOccupation, Map.copyOf(details));
    }

    private static String normalizeGender(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        return switch (raw.trim().toUpperCase(java.util.Locale.ROOT)) {
            case "M", "MALE", "BOY" -> "MALE";
            case "F", "FEMALE", "GIRL" -> "FEMALE";
            case "O", "OTHER" -> "OTHER";
            default -> raw.trim().toUpperCase(java.util.Locale.ROOT);
        };
    }

    private boolean matches(Existing existing, Incoming incoming, Long yearId) {
        var prior = existing.profile();
        return yearId.equals(existing.yearId()) && "ACTIVE".equalsIgnoreCase(existing.status())
                && prior.placement().equals(incoming.placement())
                && prior.firstName().equals(incoming.firstName())
                && optionalMatch(incoming.lastName(), prior.lastName())
                && optionalMatch(incoming.gender(), prior.gender())
                && optionalMatch(incoming.guardianName(), prior.guardianName())
                && optionalMatch(incoming.guardianRelation(), prior.guardianRelation())
                && optionalMatch(incoming.guardianPhone(), prior.guardianPhone())
                && optionalMatch(incoming.guardianEmail(), prior.guardianEmail())
                && optionalMatch(incoming.guardianOccupation(), prior.guardianOccupation())
                && incoming.details().entrySet().stream()
                        .allMatch(entry -> optionalMatch(entry.getValue(), prior.details().get(entry.getKey())))
                && (incoming.dateOfBirth() == null || incoming.dateOfBirth().equals(prior.dateOfBirth()))
                && (incoming.admissionDate() == null || incoming.admissionDate().equals(prior.admissionDate()));
    }

    private boolean optionalMatch(String supplied, String prior) {
        return supplied.isEmpty() || supplied.equals(prior);
    }

    private String blank(String value) {
        return value == null ? "" : value;
    }

    private LocalDate date(Map<String, String> row, String field) {
        String value = row.get(field);
        if (value.isEmpty()) {
            return null;
        }
        try {
            if (!value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
                throw new InvalidRow(field, "Use an ISO date in YYYY-MM-DD format.");
            }
            return LocalDate.parse(value);
        } catch (DateTimeParseException error) {
            throw new InvalidRow(field, "Use a valid calendar date in YYYY-MM-DD format.");
        }
    }

    private static class InvalidRow extends RuntimeException {
        private final String field;

        private InvalidRow(String field, String message) {
            super(message);
            this.field = field;
        }
    }
}
