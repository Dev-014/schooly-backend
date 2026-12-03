package com.school.erp.service.importing;

import com.school.erp.dto.academic.SubjectRequest;
import com.school.erp.service.academic.AcademicService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SubjectImportTest {
    @Test
    void createsThroughAcademicServiceAndBlocksRepeatedNames() {
        var jdbc = mock(JdbcTemplate.class);
        var academics = mock(AcademicService.class);
        when(jdbc.query(anyString(), any(RowMapper.class), anyLong())).thenReturn(List.of());
        var importer = new SchoolMasterImport(jdbc, academics, new NumberSequence(jdbc));
        var row = new HashMap<>(Map.of("_row", "1", "subject_name", "Mathematics", "type", "THEORY",
                "credits", "3", "grade_level", ""));
        var plan = importer.subjects(7L, List.of(row), "digest");
        assertEquals(1, plan.preview().creates());
        plan.apply().run();
        verify(academics).createSubject(new SubjectRequest(7L, "Mathematics", "THEORY", 3, null));
        var second = new HashMap<>(row);
        second.put("_row", "2");
        assertEquals(1, importer.subjects(7L, List.of(row, second), "digest").preview().blocked());
    }
}
