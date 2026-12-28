package com.school.erp.service.importing;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class FrontOfficeImportTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final FrontOfficeImport importer = new FrontOfficeImport(jdbc);

    private Map<String, String> row(long num, Map<String, String> values) {
        var map = new LinkedHashMap<String, String>();
        for (String h : FrontOfficeImport.HEADERS) {
            map.put(h, "");
        }
        map.putAll(values);
        map.put("_row", Long.toString(num));
        return map;
    }

    @Test
    void createsEnquiryWithDefaultTodayDateAndAutoNumber() {
        doNothing().when(jdbc).query(anyString(), any(RowCallbackHandler.class), anyLong());
        when(jdbc.query(anyString(), any(RowMapper.class), anyLong())).thenReturn(List.of());

        var rows = List.of(row(1, Map.of(
                "student_name", "Aarav Patel",
                "parent_name", "Rohan Patel",
                "phone", "9876543210",
                "email", "rohan@example.com",
                "source", "Walk-in",
                "detailed_notes", "Requested campus tour."
        )));

        var plan = importer.enquiries(1L, rows, "digest-1");
        assertEquals(1, plan.preview().total());
        assertEquals(1, plan.preview().creates());
        assertEquals(0, plan.preview().blocked());
        assertEquals(1, plan.preview().recordsToCreate().get("admissionEnquiries"));
        assertTrue(plan.results().get(0).message().contains("automatic enquiry number"));
    }

    @Test
    void blocksInvalidStatusAndBadDates() {
        doNothing().when(jdbc).query(anyString(), any(RowCallbackHandler.class), anyLong());
        when(jdbc.query(anyString(), any(RowMapper.class), anyLong())).thenReturn(List.of());

        var rows = List.of(
                row(1, Map.of("student_name", "Aarav", "status", "UNKNOWN")),
                row(2, Map.of("student_name", "Diya", "enquiry_date", "01-06-2026"))
        );

        var plan = importer.enquiries(1L, rows, "digest-2");
        assertEquals(0, plan.preview().creates());
        assertEquals(2, plan.preview().blocked());
        assertEquals("status", plan.results().get(0).field());
        assertEquals("enquiry_date", plan.results().get(1).field());
    }

    @Test
    void blocksDuplicateBlankEnquiryNumberRowsWithinFile() {
        doNothing().when(jdbc).query(anyString(), any(RowCallbackHandler.class), anyLong());
        when(jdbc.query(anyString(), any(RowMapper.class), anyLong())).thenReturn(List.of());

        String today = LocalDate.now().toString();
        var rows = List.of(
                row(1, Map.of("student_name", "Aarav", "phone", "9876543210", "enquiry_date", today)),
                row(2, Map.of("student_name", "Aarav", "phone", "9876543210", "enquiry_date", today))
        );

        var plan = importer.enquiries(1L, rows, "digest-3");
        assertEquals(1, plan.preview().creates());
        assertEquals(1, plan.preview().blocked());
        assertEquals("student_name", plan.results().get(1).field());
    }
}
