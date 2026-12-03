package com.school.erp.service.importing;

import com.school.erp.entity.auth.UserRole;
import com.school.erp.security.AuthContextHolder;
import com.school.erp.security.AuthenticatedUser;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"app.school-import.enabled=true", "spring.flyway.enabled=false"})
@EnabledIfEnvironmentVariable(named = "SCHOOL_IMPORT_SHARED_CHECK", matches = "1000")
class SharedSchoolImportVerificationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired SchoolImportService imports;
    @Autowired SchoolImportQueue queue;
    @Autowired com.school.erp.repository.auth.UserRepository users;
    @Autowired com.school.erp.repository.hr.StaffRepository staffRepository;

    @AfterEach
    void clearContext() {
        AuthContextHolder.clear();
    }

    @Test
    @Transactional
    void validatesExistingRecordsThroughTheRealQueueAndRollsBack() throws Exception {
        verifyInsertStatements();
        long schoolId = 1000L;
        Long admin = jdbc.queryForObject("""
                SELECT m.user_id FROM user_role_mappings m
                JOIN roles r ON r.id = m.role_id JOIN users u ON u.id = m.user_id
                WHERE m.school_id = ? AND m.is_active AND r.is_active AND r.archetype = 'SCHOOL_ADMIN'
                  AND upper(u.status) = 'ACTIVE' ORDER BY m.user_id LIMIT 1
                """, Long.class, schoolId);
        AuthContextHolder.set(new AuthenticatedUser(admin, schoolId, UserRole.ADMIN));
        Map<String, Object> existing = jdbc.queryForMap("""
                SELECT c.name AS class_name, s.name AS section_name
                FROM class c JOIN sections s ON s.class_id = c.id AND s.school_id = c.school_id
                WHERE c.school_id = ? ORDER BY c.id, s.id LIMIT 1
                """, schoolId);
        verifyExisting(schoolId, "CLASSES_AND_SECTIONS", 1, null,
                new Object[]{"class_name", "grade", "section_name", "room_number", "capacity"},
                new Object[]{existing.get("class_name"), "", existing.get("section_name"), "", ""});

        Map<String, Object> subject = jdbc.queryForMap("""
                SELECT name, type, credits FROM subjects s WHERE school_id = ? AND upper(status) = 'ACTIVE'
                    AND upper(type) IN ('THEORY', 'PRACTICAL') AND credits >= 0
                    AND (SELECT count(*) FROM subjects d WHERE d.school_id = s.school_id
                         AND lower(btrim(d.name)) = lower(btrim(s.name))) = 1
                ORDER BY id LIMIT 1
                """, schoolId);
        verifyExisting(schoolId, "SUBJECTS", 1, null,
                new Object[]{"subject_name", "type", "credits", "grade_level"},
                new Object[]{subject.get("name"), subject.get("type"), subject.get("credits"), ""});

        Map<String, Object> student = jdbc.queryForMap("""
                SELECT t.admission_no, t.first_name, t.guardian_name, c.name AS class_name, s.name AS section_name, y.id AS year_id
                FROM student t JOIN academic_years y ON y.id = t.academic_year_id AND y.school_id = t.school_id
                JOIN class c ON c.id = t.class_id AND c.school_id = t.school_id
                JOIN sections s ON s.id = t.section_id AND s.class_id = c.id AND s.school_id = c.school_id
                WHERE t.school_id = ? AND upper(t.status) = 'ACTIVE' AND upper(y.status) = 'ACTIVE'
                    AND nullif(btrim(t.first_name), '') IS NOT NULL AND nullif(btrim(t.guardian_name), '') IS NOT NULL ORDER BY t.id LIMIT 1
                """, schoolId);
        verifyExisting(schoolId, "STUDENTS_AND_PLACEMENTS", 3, ((Number) student.get("year_id")).longValue(),
                new Object[]{"admission_no", "first_name", "last_name", "date_of_birth", "gender", "admission_date",
                        "class_name", "section_name", "guardian_name", "guardian_relation", "guardian_phone",
                        "guardian_email", "guardian_occupation", "roll_number", "blood_group", "religion", "nationality",
                        "previous_school", "address", "permanent_address"},
                new Object[]{student.get("admission_no"), student.get("first_name"), "", "", "", "",
                        student.get("class_name"), student.get("section_name"), student.get("guardian_name"), "", "", "", "", "", "", "", "", "", "", ""});

        long staffSchool = 1003L;
        Long staffAdmin = jdbc.queryForObject("""
                SELECT m.user_id FROM user_role_mappings m JOIN roles r ON r.id = m.role_id
                JOIN users u ON u.id = m.user_id WHERE m.school_id = ? AND m.is_active AND r.is_active
                    AND r.archetype = 'SCHOOL_ADMIN' AND upper(u.status) = 'ACTIVE' ORDER BY m.user_id LIMIT 1
                """, Long.class, staffSchool);
        AuthContextHolder.set(new AuthenticatedUser(staffAdmin, staffSchool, UserRole.ADMIN));
        Map<String, Object> staff = jdbc.queryForMap("""
                SELECT id, staff_code, first_name FROM staff WHERE school_id = ? AND staff_code IS NOT NULL
                    AND nullif(btrim(first_name), '') IS NOT NULL AND upper(status) = 'ACTIVE' ORDER BY id LIMIT 1
                """, staffSchool);
        assertTrue(staffRepository.findForActivation(((Number) staff.get("id")).longValue(), staffSchool).isPresent());
        String existingPhone = jdbc.queryForObject("SELECT phone FROM users WHERE phone IS NOT NULL ORDER BY id LIMIT 1", String.class);
        assertTrue(users.findByPhoneForUpdate(existingPhone).isPresent());
        verifyExisting(staffSchool, "STAFF_PROFILES", 1, null,
                new Object[]{"staff_code", "first_name", "last_name", "department", "designation", "joining_date", "phone", "email"},
                new Object[]{staff.get("staff_code"), staff.get("first_name"), "", "", "", "", "", ""});
    }

    private void verifyInsertStatements() {
        jdbc.execute("""
                PREPARE verify_class_insert AS INSERT INTO class (school_id, name, grade) VALUES ($1, $2, $3)
                """);
        jdbc.execute("""
                PREPARE verify_section_insert AS
                INSERT INTO sections (school_id, class_id, name, room_number, capacity)
                VALUES ($1, $2, $3, NULLIF($4, ''), $5)
                """);
        jdbc.execute("""
                PREPARE verify_staff_insert AS
                INSERT INTO staff (school_id, staff_code, first_name, last_name, department_id, designation_id,
                    department, designation, joining_date, phone, email, status)
                VALUES ($1, $2, $3, NULLIF($4, ''), $5, $6, $7, $8, $9, NULLIF($10, ''), NULLIF($11, ''), 'ACTIVE')
                """);
        jdbc.execute("""
                PREPARE verify_student_insert AS
                INSERT INTO student (school_id, academic_year_id, class_id, section_id, admission_no,
                    first_name, last_name, name, gender, date_of_birth, admission_date, status,
                    guardian_name, guardian_relation, guardian_phone, guardian_email, guardian_occupation,
                    roll_number, blood_group, religion, nationality, previous_school, address, permanent_address)
                VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11, 'ACTIVE', $12, $13, $14, $15, $16,
                    $17, $18, $19, $20, $21, $22, $23)
                """);
        jdbc.execute("DEALLOCATE verify_class_insert");
        jdbc.execute("DEALLOCATE verify_section_insert");
        jdbc.execute("DEALLOCATE verify_staff_insert");
        jdbc.execute("DEALLOCATE verify_student_insert");
    }

    private void verifyExisting(long schoolId, String dataset, int version, Long yearId,
                                Object[] headers, Object[] values) throws Exception {
        StringBuilder csv = new StringBuilder();
        try (var printer = new CSVPrinter(csv, CSVFormat.RFC4180)) {
            printer.printRecord(headers);
            printer.printRecord(values);
        }
        var file = new MockMultipartFile("file", "school-data.csv", "text/csv",
                csv.toString().getBytes(StandardCharsets.UTF_8));
        var staged = imports.upload(schoolId, dataset, version, yearId, file);
        java.util.Optional<SchoolImportQueue.Claim> candidate = java.util.Optional.empty();
        for (int attempt = 0; attempt < 20 && candidate.isEmpty(); attempt++) {
            candidate = queue.claim();
            if (candidate.isEmpty()) {
                Thread.sleep(250);
            }
        }
        var claim = candidate.orElseThrow();
        assertEquals(staged.id(), claim.jobId());
        imports.processQueued(schoolId, claim.jobId(), claim.token());
        var result = imports.get(schoolId, staged.id());
        assertEquals("COMPLETED_NO_CHANGES", result.status(), dataset);
        assertEquals(1, result.preview().matches(), dataset);
    }
}
