package com.school.erp.service.importing;

import com.school.erp.service.superadmin.EntitlementService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.ParameterizedPreparedStatementSetter;
import java.sql.PreparedStatement;
import java.util.Collection;

import java.sql.ResultSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class StudentPlacementImportTest {
    @Test
    void reviewsGuardianDetailsWithTheStudentAndRejectsInvalidContact() throws Exception {
        var jdbc = mock(JdbcTemplate.class);
        var entitlements = mock(EntitlementService.class);
        when(jdbc.queryForList(anyString(), eq(Long.class), anyLong())).thenReturn(List.of(7L));
        when(entitlements.getMaxAllowedStudents(1L)).thenReturn(100);
        doAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            if (sql.contains("FROM sections")) {
                ResultSet rs = mock(ResultSet.class);
                when(rs.getString("class_name")).thenReturn("Grade 7");
                when(rs.getString("section_name")).thenReturn("A");
                when(rs.getLong("class_id")).thenReturn(10L);
                when(rs.getLong("section_id")).thenReturn(20L);
                invocation.<RowCallbackHandler>getArgument(1).processRow(rs);
            }
            return null;
        }).when(jdbc).query(anyString(), any(RowCallbackHandler.class), anyLong());
        var importer = new StudentPlacementImport(jdbc, entitlements, new NumberSequence(jdbc));
        Map<String, String> row = new HashMap<>(Map.ofEntries(
                Map.entry("_row", "1"), Map.entry("admission_no", "001"), Map.entry("first_name", "Asha"),
                Map.entry("last_name", "Shah"), Map.entry("gender", "Female"), Map.entry("date_of_birth", ""),
                Map.entry("admission_date", ""), Map.entry("class_name", "Grade 7"), Map.entry("section_name", "A"),
                Map.entry("guardian_name", "Rani Shah"), Map.entry("guardian_relation", "MOTHER"),
                Map.entry("guardian_phone", "9876543210"), Map.entry("guardian_email", "rani@example.test"),
                Map.entry("guardian_occupation", "Teacher")));
        row.put("roll_number", "012");
        row.put("blood_group", "O+");
        row.put("address", "First Street");
        var valid = importer.plan(1L, 7L, List.of(row), "digest");
        assertEquals(1, valid.preview().creates());
        var statement = mock(PreparedStatement.class);
        doAnswer(invocation -> {
            Collection<?> batch = invocation.getArgument(1);
            ParameterizedPreparedStatementSetter<Object> setter = invocation.getArgument(3);
            setter.setValues(statement, batch.iterator().next());
            return new int[0][];
        }).when(jdbc).batchUpdate(anyString(), anyCollection(), anyInt(), any(ParameterizedPreparedStatementSetter.class));
        valid.apply().run();
        verify(statement).setString(12, "Rani Shah");
        verify(statement).setString(17, "012");
        verify(statement).setString(18, "O+");
        verify(statement).setString(22, "First Street");
        row.put("guardian_email", "invalid");
        var invalid = importer.plan(1L, 7L, List.of(row), "digest");
        assertEquals(1, invalid.preview().blocked());
        assertEquals("guardian_email", invalid.results().get(0).field());
    }

    @Test
    void usesSelectedClassAndSectionWhenCsvColumnsAreBlankAndBlocksMismatchedRows() throws Exception {
        var jdbc = mock(JdbcTemplate.class);
        var entitlements = mock(EntitlementService.class);
        when(jdbc.queryForList(anyString(), eq(Long.class), anyLong())).thenReturn(List.of(7L));
        when(entitlements.getMaxAllowedStudents(1L)).thenReturn(100);
        doAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            if (sql.contains("FROM sections")) {
                ResultSet rs = mock(ResultSet.class);
                when(rs.getString("class_name")).thenReturn("Grade 7", "Grade 8");
                when(rs.getString("section_name")).thenReturn("A", "B");
                when(rs.getLong("class_id")).thenReturn(10L, 11L);
                when(rs.getLong("section_id")).thenReturn(20L, 21L);
                var handler = invocation.<RowCallbackHandler>getArgument(1);
                handler.processRow(rs);
                handler.processRow(rs);
            }
            return null;
        }).when(jdbc).query(anyString(), any(RowCallbackHandler.class), anyLong());

        var importer = new StudentPlacementImport(jdbc, entitlements, new NumberSequence(jdbc));
        Map<String, String> blankScopeRow = new HashMap<>(Map.ofEntries(
                Map.entry("_row", "1"), Map.entry("admission_no", "002"), Map.entry("first_name", "Riya"),
                Map.entry("last_name", "Verma"), Map.entry("gender", "Female"), Map.entry("date_of_birth", ""),
                Map.entry("admission_date", ""), Map.entry("class_name", ""), Map.entry("section_name", ""),
                Map.entry("guardian_name", ""), Map.entry("guardian_relation", ""),
                Map.entry("guardian_phone", ""), Map.entry("guardian_email", ""),
                Map.entry("guardian_occupation", "")));

        var plan = importer.plan(1L, 7L, 10L, 20L, List.of(blankScopeRow), "digest");
        assertEquals(1, plan.preview().creates());
        assertEquals(0, plan.preview().blocked());

        var statement = mock(PreparedStatement.class);
        doAnswer(invocation -> {
            Collection<?> batch = invocation.getArgument(1);
            ParameterizedPreparedStatementSetter<Object> setter = invocation.getArgument(3);
            setter.setValues(statement, batch.iterator().next());
            return new int[0][];
        }).when(jdbc).batchUpdate(anyString(), anyCollection(), anyInt(), any(ParameterizedPreparedStatementSetter.class));
        plan.apply().run();
        verify(statement).setLong(3, 10L);
        verify(statement).setLong(4, 20L);

        // Matching class & section passes
        blankScopeRow.put("class_name", "Grade 7");
        blankScopeRow.put("section_name", "A");
        var matched = importer.plan(1L, 7L, 10L, 20L, List.of(blankScopeRow), "digest");
        assertEquals(1, matched.preview().creates());
        assertEquals(0, matched.preview().blocked());

        // Mismatched class & section is blocked
        blankScopeRow.put("class_name", "Grade 8");
        blankScopeRow.put("section_name", "B");
        var mismatched = importer.plan(1L, 7L, 10L, 20L, List.of(blankScopeRow), "digest");
        assertEquals(1, mismatched.preview().blocked());
        assertEquals("section_name", mismatched.results().get(0).field());

        // Partial class without section is blocked
        blankScopeRow.put("class_name", "Grade 7");
        blankScopeRow.put("section_name", "");
        var partial = importer.plan(1L, 7L, 10L, 20L, List.of(blankScopeRow), "digest");
        assertEquals(1, partial.preview().blocked());
        assertEquals("section_name", partial.results().get(0).field());
    }
}
