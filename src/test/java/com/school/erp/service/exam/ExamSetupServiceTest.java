package com.school.erp.service.exam;

import com.school.erp.dto.exam.ExamSetupRequest;
import com.school.erp.dto.exam.ExamSetupResponse;
import com.school.erp.entity.exam.ExamSetup;
import com.school.erp.entity.exam.ExamTerm;
import com.school.erp.entity.superadmin.School;
import com.school.erp.exception.BadRequestException;
import com.school.erp.repository.exam.ExamApplicabilityRepository;
import com.school.erp.repository.exam.ExamScheduleRepository;
import com.school.erp.repository.exam.ExamSetupRepository;
import com.school.erp.repository.exam.ExamStudentEligibilityRepository;
import com.school.erp.repository.exam.ExamSubjectConfigRepository;
import com.school.erp.repository.exam.ExamTermRepository;
import com.school.erp.repository.superadmin.SchoolRepository;
import com.school.erp.security.AuthContextService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ExamSetupServiceTest {

    @Mock private AuthContextService authContextService;
    @Mock private ExamSetupRepository examSetupRepository;
    @Mock private ExamTermRepository examTermRepository;
    @Mock private ExamScheduleRepository examScheduleRepository;
    @Mock private ExamApplicabilityRepository examApplicabilityRepository;
    @Mock private ExamSubjectConfigRepository examSubjectConfigRepository;
    @Mock private ExamStudentEligibilityRepository examStudentEligibilityRepository;
    @Mock private SchoolRepository schoolRepository;

    @InjectMocks
    private ExamSetupService service;

    private School school;
    private ExamTerm term;

    @BeforeEach
    void setUp() {
        school = new School();
        school.setId(1L);
        term = new ExamTerm();
        term.setId(10L);
        term.setName("Term 1");
        term.setSchool(school);

        when(authContextService.resolveSchoolId(any())).thenReturn(1L);
        when(schoolRepository.findById(1L)).thenReturn(Optional.of(school));
        when(examTermRepository.findByIdAndSchoolId(10L, 1L)).thenReturn(Optional.of(term));
    }

    @Test
    void createSetup_persistsValidDefaultMinAndMaxMarks() {
        ExamSetupRequest req = new ExamSetupRequest();
        req.setTermId(10L);
        req.setName("Unit Test 2");
        req.setDefaultMaxMarks(new BigDecimal("50"));
        req.setDefaultPassingMarks(new BigDecimal("18"));

        when(examSetupRepository.save(any(ExamSetup.class))).thenAnswer(inv -> {
            ExamSetup s = inv.getArgument(0);
            s.setId(99L);
            return s;
        });
        when(examSetupRepository.countSchedulesByExamSetupId(99L)).thenReturn(0L);
        when(examApplicabilityRepository.countBySchoolIdAndExamSetupId(1L, 99L)).thenReturn(0);
        when(examSubjectConfigRepository.findBySchoolIdAndExamSetupId(1L, 99L)).thenReturn(List.of());
        when(examStudentEligibilityRepository.findBySchoolIdAndExamSetupId(1L, 99L)).thenReturn(List.of());

        ExamSetupResponse res = service.createSetup(1L, req);

        assertEquals(new BigDecimal("50"), res.getDefaultMaxMarks());
        assertEquals(new BigDecimal("18"), res.getDefaultPassingMarks());
    }

    @Test
    void createSetup_rejectsPassingMarksGreaterThanMaxMarks() {
        ExamSetupRequest req = new ExamSetupRequest();
        req.setTermId(10L);
        req.setName("Unit Test 2");
        req.setDefaultMaxMarks(new BigDecimal("40"));
        req.setDefaultPassingMarks(new BigDecimal("45"));

        assertThrows(BadRequestException.class, () -> service.createSetup(1L, req));
    }
}
