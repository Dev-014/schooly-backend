package com.school.erp.service.importing;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import static com.school.erp.service.importing.ImportReview.*;

@Component
@RequiredArgsConstructor
class FrontOfficeImport {
    static final List<String> HEADERS = List.of(
            "enquiry_number", "student_name", "parent_name", "phone", "email",
            "enquiry_date", "next_follow_up_date", "source", "status",
            "class_name", "number_of_children", "assigned_to_staff_code", "detailed_notes"
    );

    private static final Set<String> VALID_STATUSES = Set.of("ACTIVE", "CONVERTED", "PASSIVE", "LOST");

    private final JdbcTemplate jdbc;

    private record ExistingEnquiry(
            long id,
            String enquiryNumber,
            String studentName,
            String parentName,
            String phone,
            String email,
            LocalDate enquiryDate,
            LocalDate nextFollowUpDate,
            String source,
            String status,
            Long classId,
            Integer numberOfChildren,
            Long assignedToId,
            String detailedNotes
    ) {}

    private record ClassRef(long id, String name) {}
    private record StaffRef(long id, String staffCode) {}

    private record EnquiryInsert(
            String enquiryNumber,
            String studentName,
            String parentName,
            String phone,
            String email,
            LocalDate enquiryDate,
            LocalDate nextFollowUpDate,
            String source,
            String status,
            Long classId,
            int numberOfChildren,
            Long assignedToId,
            String detailedNotes
    ) {}

    SchoolImportService.Plan enquiries(long schoolId, List<Map<String, String>> rows, String digest) {
        var existingByNumber = new HashMap<String, ExistingEnquiry>();
        var existingByFallback = new HashMap<String, ExistingEnquiry>();
        var existingNumbers = new HashSet<String>();

        jdbc.query("""
                SELECT id, enquiry_number, student_name, parent_name, phone, email,
                       enquiry_date, next_follow_up_date, source, status,
                       class_id, number_of_children, assigned_to, detailed_notes
                FROM admission_enquiries
                WHERE school_id = ?
                """, rs -> {
            var item = new ExistingEnquiry(
                    rs.getLong("id"),
                    rs.getString("enquiry_number"),
                    rs.getString("student_name"),
                    rs.getString("parent_name"),
                    rs.getString("phone"),
                    rs.getString("email"),
                    rs.getObject("enquiry_date", LocalDate.class),
                    rs.getObject("next_follow_up_date", LocalDate.class),
                    rs.getString("source"),
                    rs.getString("status"),
                    rs.getObject("class_id", Long.class),
                    rs.getObject("number_of_children", Integer.class),
                    rs.getObject("assigned_to", Long.class),
                    rs.getString("detailed_notes")
            );
            if (item.enquiryNumber() != null && !item.enquiryNumber().isBlank()) {
                String numKey = key(item.enquiryNumber());
                existingByNumber.put(numKey, item);
                existingNumbers.add(numKey);
            }
            existingByFallback.putIfAbsent(fallbackKey(item.studentName(), item.phone(), item.enquiryDate()), item);
        }, schoolId);

        var classesByKey = jdbc.query(
                "SELECT id, name FROM class WHERE school_id = ?",
                (rs, n) -> new ClassRef(rs.getLong(1), rs.getString(2)), schoolId
        ).stream().collect(Collectors.groupingBy(c -> key(c.name())));

        var staffByCode = jdbc.query(
                "SELECT id, staff_code FROM staff WHERE school_id = ? AND upper(status) = 'ACTIVE' AND staff_code IS NOT NULL",
                (rs, n) -> new StaffRef(rs.getLong(1), rs.getString(2)), schoolId
        ).stream().collect(Collectors.groupingBy(s -> key(s.staffCode())));

        LocalDate today = LocalDate.now();
        var report = new ImportReview(digest + "|date:" + today);
        var seenNumbers = new HashSet<String>();
        var seenFallbacks = new HashSet<String>();
        var inserts = new ArrayList<EnquiryInsert>();

        for (var row : rows) {
            try {
                String enquiryNumber = field(row, "enquiry_number", 50, false);
                if (!enquiryNumber.isEmpty() && !seenNumbers.add(key(enquiryNumber))) {
                    throw new Invalid("enquiry_number", "Enquiry number is repeated in the file.");
                }

                String studentName = field(row, "student_name", 255, true);
                String parentName = field(row, "parent_name", 255, false);
                String phone = field(row, "phone", 50, false);
                String email = SchoolMasterImport.email(row);

                LocalDate enquiryDate = date(row, "enquiry_date");
                if (enquiryDate == null) {
                    enquiryDate = today;
                }
                LocalDate nextFollowUpDate = date(row, "next_follow_up_date");

                String source = field(row, "source", 100, false);
                if (source.isEmpty()) {
                    source = "Website";
                }

                String rawStatus = field(row, "status", 50, false);
                String status = rawStatus.isEmpty() ? "ACTIVE" : rawStatus.toUpperCase(Locale.ROOT);
                if (!VALID_STATUSES.contains(status)) {
                    throw new Invalid("status", "Choose ACTIVE, CONVERTED, PASSIVE, or LOST.");
                }

                String className = field(row, "class_name", 255, false);
                Long classId = null;
                if (!className.isEmpty()) {
                    var matches = classesByKey.getOrDefault(key(className), List.of());
                    if (matches.size() != 1) {
                        throw new Invalid("class_name", "Choose an existing and unambiguous class in this school.");
                    }
                    classId = matches.get(0).id();
                }

                Integer numberOfChildren = number(row, "number_of_children", 1);
                if (numberOfChildren == null) {
                    numberOfChildren = 1;
                }

                String staffCode = field(row, "assigned_to_staff_code", 100, false);
                Long assignedToId = null;
                if (!staffCode.isEmpty()) {
                    var matches = staffByCode.getOrDefault(key(staffCode), List.of());
                    if (matches.size() != 1) {
                        throw new Invalid("assigned_to_staff_code", "Choose an active staff code in this school.");
                    }
                    assignedToId = matches.get(0).id();
                }

                String detailedNotes = field(row, "detailed_notes", 1_000, false);
                var resolution = Arrays.asList(enquiryNumber, studentName, parentName, phone, email,
                        enquiryDate, nextFollowUpDate, source, status, classId, numberOfChildren, assignedToId);

                if (!enquiryNumber.isEmpty()) {
                    ExistingEnquiry existing = existingByNumber.get(key(enquiryNumber));
                    if (existing != null) {
                        if (!matchesExisting(existing, studentName, parentName, phone, email, enquiryDate,
                                source, status, classId)) {
                            throw new Invalid("enquiry_number", "Existing enquiry conflicts with this enquiry number.");
                        }
                        report.match(row, "Admission enquiry already matches.", existing.id());
                        continue;
                    }
                } else {
                    String fbKey = fallbackKey(studentName, phone, enquiryDate);
                    if (!seenFallbacks.add(fbKey)) {
                        throw new Invalid("student_name", "Duplicate enquiry for the same student, phone, and date in this file.");
                    }
                    ExistingEnquiry existing = existingByFallback.get(fbKey);
                    if (existing != null) {
                        report.match(row, "Admission enquiry already exists.", existing.id());
                        continue;
                    }
                }

                inserts.add(new EnquiryInsert(
                        enquiryNumber, studentName, parentName, phone, email,
                        enquiryDate, nextFollowUpDate, source, status,
                        classId, numberOfChildren, assignedToId, detailedNotes
                ));
                String msg = enquiryNumber.isEmpty()
                        ? "Create admission enquiry with an automatic enquiry number."
                        : "Create admission enquiry.";
                report.create(row, msg, resolution, "admissionEnquiries");
            } catch (Invalid error) {
                report.block(row, error);
            }
        }

        return report.build(() -> applyEnquiries(schoolId, inserts, existingNumbers, today.getYear()));
    }

    private boolean matchesExisting(ExistingEnquiry existing, String studentName, String parentName,
                                    String phone, String email, LocalDate enquiryDate,
                                    String source, String status, Long classId) {
        return Objects.equals(key(studentName), key(blank(existing.studentName())))
                && optional(parentName, existing.parentName())
                && optional(phone, existing.phone())
                && optional(email, existing.email())
                && Objects.equals(enquiryDate, existing.enquiryDate())
                && (source.isEmpty() || source.equalsIgnoreCase(blank(existing.source())))
                && (status.isEmpty() || status.equalsIgnoreCase(blank(existing.status())))
                && (classId == null || classId.equals(existing.classId()));
    }

    private void applyEnquiries(long schoolId, List<EnquiryInsert> inserts, Set<String> existingNumbers, int year) {
        if (inserts.isEmpty()) {
            return;
        }
        var taken = new HashSet<>(existingNumbers);
        for (var item : inserts) {
            if (!item.enquiryNumber().isEmpty()) {
                taken.add(key(item.enquiryNumber()));
            }
        }
        long counter = existingNumbers.size() + 1L;
        var resolved = new ArrayList<EnquiryInsert>(inserts.size());
        for (var item : inserts) {
            String number = item.enquiryNumber();
            if (number.isEmpty()) {
                String candidate;
                do {
                    candidate = String.format("#ADM-%d-%03d", year, counter++);
                } while (!taken.add(key(candidate)));
                number = candidate;
            }
            resolved.add(new EnquiryInsert(
                    number, item.studentName(), item.parentName(), item.phone(), item.email(),
                    item.enquiryDate(), item.nextFollowUpDate(), item.source(), item.status(),
                    item.classId(), item.numberOfChildren(), item.assignedToId(), item.detailedNotes()
            ));
        }

        jdbc.batchUpdate("""
                INSERT INTO admission_enquiries (
                    school_id, enquiry_number, student_name, parent_name, phone, email,
                    enquiry_date, next_follow_up_date, source, status,
                    class_id, number_of_children, assigned_to, detailed_notes
                ) VALUES (
                    ?, ?, ?, NULLIF(?, ''), NULLIF(?, ''), NULLIF(?, ''),
                    ?, ?, ?, ?,
                    ?, ?, ?, NULLIF(?, '')
                )
                """, resolved, 200, (ps, item) -> {
            ps.setLong(1, schoolId);
            ps.setString(2, item.enquiryNumber());
            ps.setString(3, item.studentName());
            ps.setString(4, item.parentName());
            ps.setString(5, item.phone());
            ps.setString(6, item.email());
            ps.setObject(7, item.enquiryDate());
            ps.setObject(8, item.nextFollowUpDate());
            ps.setString(9, item.source());
            ps.setString(10, item.status());
            ps.setObject(11, item.classId());
            ps.setInt(12, item.numberOfChildren());
            ps.setObject(13, item.assignedToId());
            ps.setString(14, item.detailedNotes());
        });
    }

    private static String fallbackKey(String studentName, String phone, LocalDate enquiryDate) {
        return key(blank(studentName)) + "|" + key(blank(phone)) + "|" + (enquiryDate == null ? "" : enquiryDate);
    }
}
