package com.school.erp.service.importing;

import com.school.erp.exception.BadRequestException;
import com.school.erp.service.academic.AcademicService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ParameterizedPreparedStatementSetter;
import org.springframework.jdbc.core.RowMapper;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SchoolMasterStaffImportTest {

    @Test
    @SuppressWarnings("unchecked")
    void assignsSelectedRoleWhenImportingStaffWithPhone() {
        var jdbc = mock(JdbcTemplate.class);
        var academics = mock(AcademicService.class);
        var importer = new SchoolMasterImport(jdbc, academics, new NumberSequence(jdbc));

        when(jdbc.queryForList(contains("FROM roles"), eq(String.class), eq("role_teacher_global"), eq(1L)))
                .thenReturn(List.of("Teacher"));
        when(jdbc.query(contains("FROM school_departments"), any(RowMapper.class), eq(1L)))
                .thenReturn(List.of());
        when(jdbc.query(contains("FROM school_designations"), any(RowMapper.class), eq(1L)))
                .thenReturn(List.of());
        when(jdbc.queryForList(contains("SELECT id FROM users WHERE phone = ?"), eq(Long.class), eq("9876543210")))
                .thenReturn(List.of());
        when(jdbc.queryForObject(contains("INSERT INTO users"), eq(Long.class),
                eq("9876543210"), eq("Nisha Shah"), eq("nisha@example.test")))
                .thenReturn(55L);
        when(jdbc.batchUpdate(contains("INSERT INTO staff"), anyCollection(), anyInt(), any(ParameterizedPreparedStatementSetter.class)))
                .thenReturn(new int[0][]);

        Map<String, String> row = new HashMap<>(Map.of(
                "_row", "1",
                "staff_code", "STF-001",
                "first_name", "Nisha",
                "last_name", "Shah",
                "department", "",
                "designation", "",
                "joining_date", "2025-06-01",
                "phone", "9876543210",
                "email", "nisha@example.test"
        ));

        var plan = importer.staff(1L, "role_teacher_global", List.of(row), "digest");
        assertEquals(1, plan.preview().creates());
        assertEquals(0, plan.preview().blocked());
        assertTrue(plan.results().get(0).message().contains("Teacher"));

        plan.apply().run();

        verify(jdbc).queryForObject(contains("INSERT INTO users"), eq(Long.class),
                eq("9876543210"), eq("Nisha Shah"), eq("nisha@example.test"));
        verify(jdbc).update(contains("UPDATE staff SET user_id = ?"), eq(55L), eq(1L), eq("STF-001"));
        verify(jdbc).update(contains("INSERT INTO user_role_mappings"),
                eq(1L), eq(55L), eq("role_teacher_global"),
                eq(1L), eq(55L), eq("role_teacher_global"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void blocksStaffRowMissingPhoneWhenRoleIsSelected() {
        var jdbc = mock(JdbcTemplate.class);
        var importer = new SchoolMasterImport(jdbc, mock(AcademicService.class), new NumberSequence(jdbc));

        when(jdbc.queryForList(contains("FROM roles"), eq(String.class), eq("role_teacher_global"), eq(1L)))
                .thenReturn(List.of("Teacher"));
        when(jdbc.query(contains("FROM school_departments"), any(RowMapper.class), eq(1L)))
                .thenReturn(List.of());
        when(jdbc.query(contains("FROM school_designations"), any(RowMapper.class), eq(1L)))
                .thenReturn(List.of());

        Map<String, String> row = new HashMap<>(Map.of(
                "_row", "1",
                "staff_code", "STF-002",
                "first_name", "Rohan",
                "last_name", "Patel",
                "department", "",
                "designation", "",
                "joining_date", "",
                "phone", "",
                "email", "rohan@example.test"
        ));

        var plan = importer.staff(1L, "role_teacher_global", List.of(row), "digest");
        assertEquals(0, plan.preview().creates());
        assertEquals(1, plan.preview().blocked());
        assertEquals("phone", plan.results().get(0).field());
    }

    @Test
    void rejectsInvalidOrNonStaffRole() {
        var jdbc = mock(JdbcTemplate.class);
        var importer = new SchoolMasterImport(jdbc, mock(AcademicService.class), new NumberSequence(jdbc));

        when(jdbc.queryForList(contains("FROM roles"), eq(String.class), eq("role_student_global"), eq(1L)))
                .thenReturn(List.of());

        assertThrows(BadRequestException.class,
                () -> importer.staff(1L, "role_student_global", List.of(), "digest"));
    }
}
