package com.school.erp.service.exam;

import com.school.erp.dto.exam.ExamTypeRequest;
import com.school.erp.dto.exam.ExamTypeResponse;
import com.school.erp.entity.exam.ExamType;
import com.school.erp.entity.superadmin.School;
import com.school.erp.exception.BadRequestException;
import com.school.erp.exception.ResourceNotFoundException;
import com.school.erp.repository.exam.ExamTypeRepository;
import com.school.erp.repository.superadmin.SchoolRepository;
import com.school.erp.security.AuthContextService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ExamTypeServiceTest {

    @Mock
    private AuthContextService authContextService;

    @Mock
    private ExamTypeRepository examTypeRepository;

    @Mock
    private SchoolRepository schoolRepository;

    @InjectMocks
    private ExamTypeService examTypeService;

    private School school;
    private ExamType existing;

    @BeforeEach
    void setUp() {
        school = new School();
        school.setId(4L);
        school.setName("Test Academy");

        existing = new ExamType();
        existing.setId(1L);
        existing.setSchool(school);
        existing.setName("Unit Test");
        existing.setDescription("Periodic test");
        existing.setIsActive(true);
        existing.setDisplayOrder(1);
    }

    @Test
    void getExamTypes_ActiveOnly_CallsActiveRepositoryQuery() {
        when(authContextService.resolveSchoolId(4L)).thenReturn(4L);
        when(examTypeRepository.findBySchoolIdAndIsActiveTrueOrderByDisplayOrderAscNameAsc(4L))
                .thenReturn(List.of(existing));

        List<ExamTypeResponse> result = examTypeService.getExamTypes(4L, true);

        assertEquals(1, result.size());
        assertEquals("Unit Test", result.get(0).getName());
        verify(examTypeRepository).findBySchoolIdAndIsActiveTrueOrderByDisplayOrderAscNameAsc(4L);
    }

    @Test
    void createExamType_Success() {
        when(authContextService.resolveSchoolId(4L)).thenReturn(4L);
        when(examTypeRepository.existsBySchoolIdAndNameIgnoreCase(4L, "Pre-Board")).thenReturn(false);
        when(schoolRepository.findById(4L)).thenReturn(Optional.of(school));
        when(examTypeRepository.save(any(ExamType.class))).thenAnswer(inv -> {
            ExamType t = inv.getArgument(0);
            t.setId(10L);
            return t;
        });

        ExamTypeRequest req = new ExamTypeRequest();
        req.setName("  Pre-Board  ");
        req.setDescription("Pre-board assessment");
        req.setDisplayOrder(2);
        req.setIsActive(true);

        ExamTypeResponse res = examTypeService.createExamType(4L, req);

        assertEquals(10L, res.getId());
        assertEquals("Pre-Board", res.getName());
        assertEquals("Pre-board assessment", res.getDescription());
        assertTrue(res.getIsActive());
    }

    @Test
    void createExamType_DuplicateName_ThrowsBadRequest() {
        when(authContextService.resolveSchoolId(4L)).thenReturn(4L);
        when(examTypeRepository.existsBySchoolIdAndNameIgnoreCase(4L, "Unit Test")).thenReturn(true);

        ExamTypeRequest req = new ExamTypeRequest();
        req.setName("Unit Test");

        assertThrows(BadRequestException.class, () -> examTypeService.createExamType(4L, req));
        verify(examTypeRepository, never()).save(any());
    }

    @Test
    void updateExamType_Success() {
        when(authContextService.resolveSchoolId(4L)).thenReturn(4L);
        when(examTypeRepository.findByIdAndSchoolId(1L, 4L)).thenReturn(Optional.of(existing));
        when(examTypeRepository.existsBySchoolIdAndNameIgnoreCaseAndIdNot(4L, "Periodic Test", 1L)).thenReturn(false);
        when(examTypeRepository.save(any(ExamType.class))).thenAnswer(inv -> inv.getArgument(0));

        ExamTypeRequest req = new ExamTypeRequest();
        req.setName("Periodic Test");
        req.setIsActive(false);
        req.setDisplayOrder(3);

        ExamTypeResponse res = examTypeService.updateExamType(4L, 1L, req);

        assertEquals("Periodic Test", res.getName());
        assertFalse(res.getIsActive());
        assertEquals(3, res.getDisplayOrder());
    }

    @Test
    void deleteExamType_NotFound_ThrowsResourceNotFound() {
        when(authContextService.resolveSchoolId(4L)).thenReturn(4L);
        when(examTypeRepository.findByIdAndSchoolId(99L, 4L)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> examTypeService.deleteExamType(4L, 99L));
    }
}
