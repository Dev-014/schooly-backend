package com.school.erp.service.importing;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class StaffDuplicateTest {
    private static Map<String, String> row(String number, String code, String phone, String email) {
        return new HashMap<>(Map.of("_row", number, "staff_code", code, "first_name", "Nisha", "last_name", "Shah",
                "department", "", "designation", "", "joining_date", "", "phone", phone, "email", email));
    }

    @Test
    void sharedPhoneOrEmailBlocksNewProfilesEvenWhenTheyHaveCodes() {
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.query(anyString(), any(RowMapper.class), anyLong())).thenReturn(List.of());
        var importer = new SchoolMasterImport(jdbc, null, new NumberSequence(jdbc));
        var plan = importer.staff(1L, List.of(
                row("1", "E-1", "9876543210", ""),
                row("2", "E-2", "9876543210", ""),
                row("3", "E-3", "", "n@example.test"),
                row("4", "E-4", "", "N@example.test"),
                row("5", "", "", "")), "digest");
        assertEquals(2, plan.preview().creates());
        assertEquals(3, plan.preview().blocked());
    }
}
