package com.school.erp.service.importing;

import com.school.erp.service.superadmin.EntitlementService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;

import java.sql.ResultSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AutomaticNumberTest {
    @Test
    void issuesSequentialNumbersAndSkipsOnesAlreadyUsedByHand() {
        var jdbc = mock(JdbcTemplate.class);
        doReturn(Map.of("prefix", "ADM-", "padding", 4, "next_value", 7L))
                .when(jdbc).queryForMap(anyString(), any(Object[].class));
        var issued = new NumberSequence(jdbc).allocate(1L, NumberSequence.ADMISSION, 3, Set.of("adm-0008"));
        assertEquals(List.of("ADM-0007", "ADM-0009", "ADM-0010"), issued);
        verify(jdbc).update(eq("UPDATE school_number_sequences SET next_value = ? WHERE school_id = ? AND kind = ?"),
                eq(11L), eq(1L), eq(NumberSequence.ADMISSION));
    }

    @Test
    void studentWithoutAdmissionNumberNeedsNameAndBirthDateAndIsAutoNumbered() throws Exception {
        var jdbc = mock(JdbcTemplate.class);
        var entitlements = mock(EntitlementService.class);
        when(jdbc.queryForList(anyString(), eq(Long.class), anyLong())).thenReturn(List.of(7L));
        doAnswer(invocation -> {
            if (((String) invocation.getArgument(0)).contains("FROM sections")) {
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
        Map<String, String> row = new HashMap<>(Map.of("_row", "1", "admission_no", "", "first_name", "Asha",
                "last_name", "Shah", "gender", "", "date_of_birth", "", "admission_date", "",
                "class_name", "Grade 7", "section_name", "A"));
        var missingBirthDate = importer.plan(1L, 7L, List.of(row), "digest");
        assertEquals(1, missingBirthDate.preview().blocked());
        assertEquals("date_of_birth", missingBirthDate.results().get(0).field());
        row.put("date_of_birth", "2013-04-12");
        var plan = importer.plan(1L, 7L, List.of(row), "digest");
        assertEquals(1, plan.preview().creates());
        assertTrue(plan.results().get(0).message().contains("automatic admission number"));
        var twin = new HashMap<>(row);
        twin.put("_row", "2");
        var repeated = importer.plan(1L, 7L, List.of(row, twin), "digest");
        assertEquals(1, repeated.preview().blocked(), "same name and birth date in one file is a possible duplicate");
    }

    @Test
    void numberedStudentsWithoutBirthDateAreCheckedByNameAndGuardianPhone() throws Exception {
        var jdbc = mock(JdbcTemplate.class);
        var entitlements = mock(EntitlementService.class);
        when(jdbc.queryForList(anyString(), eq(Long.class), anyLong())).thenReturn(List.of(7L));
        doAnswer(invocation -> {
            if (((String) invocation.getArgument(0)).contains("FROM sections")) {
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
        Map<String, String> first = new HashMap<>(Map.of("_row", "1", "admission_no", "A-1", "first_name", "Asha",
                "last_name", "Shah", "gender", "", "date_of_birth", "", "admission_date", "",
                "class_name", "Grade 7", "section_name", "A"));
        first.put("guardian_name", "Rani Shah");
        first.put("guardian_phone", "9876543210");
        var second = new HashMap<>(first);
        second.put("_row", "2");
        second.put("admission_no", "A-2");
        var plan = importer.plan(1L, 7L, List.of(first, second), "digest");
        assertEquals(1, plan.preview().creates());
        assertEquals(1, plan.preview().blocked());
    }
}
