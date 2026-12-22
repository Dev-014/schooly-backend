package com.school.erp.service.exam;

import com.school.erp.dto.exam.AdmitCardRosterItemResponse;
import com.school.erp.dto.exam.AdmitCardStatsResponse;
import com.school.erp.dto.exam.GenerateAdmitCardRequest;
import com.school.erp.entity.superadmin.School;
import com.school.erp.entity.academic.SchoolClass;
import com.school.erp.entity.academic.Section;
import com.school.erp.entity.student.Student;
import com.school.erp.entity.exam.ExamAdmitCard;
import com.school.erp.entity.exam.ExamSetup;
import com.school.erp.entity.finance.FeeDue;
import com.school.erp.exception.BadRequestException;
import com.school.erp.repository.superadmin.SchoolRepository;
import com.school.erp.repository.academic.SectionRepository;
import com.school.erp.repository.finance.FeeDueRepository;
import com.school.erp.repository.finance.StudentFeeAggregation;
import com.school.erp.repository.student.StudentRepository;
import com.school.erp.repository.exam.ExamAdmitCardRepository;
import com.school.erp.repository.exam.ExamApplicabilityRepository;
import com.school.erp.repository.exam.ExamScheduleRepository;
import com.school.erp.repository.exam.ExamSetupRepository;
import com.school.erp.security.AuthContextService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ExamAdmitCardServiceTest {

    @Mock
    private AuthContextService authContextService;

    @Mock
    private ExamAdmitCardRepository examAdmitCardRepository;

    @Mock
    private ExamApplicabilityRepository examApplicabilityRepository;

    @Mock
    private ExamSetupRepository examSetupRepository;

    @Mock
    private ExamScheduleRepository examScheduleRepository;

    @Mock
    private StudentRepository studentRepository;

    @Mock
    private SchoolRepository schoolRepository;

    @Mock
    private SectionRepository sectionRepository;

    @Mock
    private FeeDueRepository feeDueRepository;

    @InjectMocks
    private ExamAdmitCardService examAdmitCardService;

    private StudentFeeAggregation feeAgg(Long studentId, long total, long paid, long discount) {
        return new StudentFeeAggregation() {
            @Override
            public Long getStudentId() { return studentId; }
            @Override
            public java.math.BigDecimal getTotalFees() { return java.math.BigDecimal.valueOf(total); }
            @Override
            public java.math.BigDecimal getAmountPaid() { return java.math.BigDecimal.valueOf(paid); }
            @Override
            public java.math.BigDecimal getDiscountAmount() { return java.math.BigDecimal.valueOf(discount); }
        };
    }

    private StudentFeeAggregation paidAgg(Long studentId) {
        return feeAgg(studentId, 5000, 5000, 0);
    }

    private StudentFeeAggregation unpaidAgg(Long studentId) {
        return feeAgg(studentId, 5000, 1000, 0);
    }

    private School school;
    private SchoolClass schoolClass10;
    private Section sectionA;
    private ExamSetup examSetup;
    private Student student1;
    private Student student2;

    @BeforeEach
    void setUp() {
        school = new School();
        school.setId(4L);
        school.setName("Legal Academy");

        schoolClass10 = new SchoolClass();
        schoolClass10.setId(10L);
        schoolClass10.setName("Grade 10");
        schoolClass10.setSchool(school);

        sectionA = new Section();
        sectionA.setId(6L);
        sectionA.setName("Section A");

        examSetup = new ExamSetup();
        examSetup.setId(4L);
        examSetup.setName("Unit test");
        examSetup.setSchool(school);

        student1 = new Student();
        student1.setId(16L);
        student1.setName("Sohan Prajapat");
        student1.setAdmissionNo("ADM-16");
        student1.setRollNumber("56");
        student1.setSchool(school);
        student1.setSchoolClass(schoolClass10);
        student1.setSectionId(6L);

        student2 = new Student();
        student2.setId(12L);
        student2.setName("Kiyansh Panchal");
        student2.setAdmissionNo("ADM-12");
        student2.setRollNumber("20");
        student2.setSchool(school);
        student2.setSchoolClass(schoolClass10);
        student2.setSectionId(6L);
    }

    @Test
    void filterAdmitCards_WithExamSetupAndNoClass_SyncsEntireSchoolRoster() {
        when(authContextService.resolveSchoolId(4L)).thenReturn(4L);
        when(examSetupRepository.findByIdAndSchoolId(4L, 4L)).thenReturn(Optional.of(examSetup));
        when(studentRepository.findBySchoolId(4L)).thenReturn(List.of(student1, student2));
        when(examAdmitCardRepository.findBySchoolIdAndExamSetupId(4L, 4L)).thenReturn(List.of());
        when(sectionRepository.findAllById(any())).thenReturn(List.of(sectionA));

        ExamAdmitCard card1 = new ExamAdmitCard();
        card1.setId(1L);
        card1.setSchool(school);
        card1.setExamSetup(examSetup);
        card1.setStudent(student1);
        card1.setSchoolClass(schoolClass10);
        card1.setSection(sectionA);
        card1.setRollNumber("56");
        card1.setCardNumber("AC-4-4-ADM-16");
        card1.setStatus("PENDING");

        Page<ExamAdmitCard> mockPage = new PageImpl<>(List.of(card1), PageRequest.of(0, 10), 1);
        when(examAdmitCardRepository.filterAdmitCards(eq(4L), eq(4L), isNull(), isNull(), isNull(), any()))
                .thenReturn(mockPage);

        Page<AdmitCardRosterItemResponse> result = examAdmitCardService.filterAdmitCards(
                4L, 4L, null, null, null, PageRequest.of(0, 10));

        assertNotNull(result);
        assertEquals(1, result.getTotalElements());
        assertEquals("Sohan Prajapat", result.getContent().get(0).getStudentName());
        @SuppressWarnings("unchecked")
        org.mockito.ArgumentCaptor<List<ExamAdmitCard>> captor = org.mockito.ArgumentCaptor.forClass(List.class);
        verify(examAdmitCardRepository).saveAll(captor.capture());
        assertEquals(2, captor.getValue().size());
    }

    @Test
    void filterAdmitCards_WithClassId_SyncsClassRosterOnly() {
        when(authContextService.resolveSchoolId(4L)).thenReturn(4L);
        when(examSetupRepository.findByIdAndSchoolId(4L, 4L)).thenReturn(Optional.of(examSetup));
        when(studentRepository.findBySchoolIdAndSchoolClassId(4L, 10L)).thenReturn(List.of(student1));
        when(examAdmitCardRepository.findBySchoolIdAndExamSetupId(4L, 4L)).thenReturn(List.of());
        when(sectionRepository.findAllById(any())).thenReturn(List.of(sectionA));

        ExamAdmitCard card1 = new ExamAdmitCard();
        card1.setId(1L);
        card1.setSchool(school);
        card1.setExamSetup(examSetup);
        card1.setStudent(student1);
        card1.setSchoolClass(schoolClass10);
        card1.setSection(sectionA);
        card1.setRollNumber("56");
        card1.setCardNumber("AC-4-4-ADM-16");
        card1.setStatus("PENDING");

        Page<ExamAdmitCard> mockPage = new PageImpl<>(List.of(card1), PageRequest.of(0, 10), 1);
        when(examAdmitCardRepository.filterAdmitCards(eq(4L), eq(4L), eq(10L), isNull(), isNull(), any()))
                .thenReturn(mockPage);

        Page<AdmitCardRosterItemResponse> result = examAdmitCardService.filterAdmitCards(
                4L, 4L, 10L, null, null, PageRequest.of(0, 10));

        assertNotNull(result);
        assertEquals(1, result.getTotalElements());
        verify(studentRepository).findBySchoolIdAndSchoolClassId(4L, 10L);
        verify(studentRepository, never()).findBySchoolId(anyLong());
    }

    @Test
    void filterAdmitCards_WithApplicabilitiesConfigured_SyncsOnlyApplicableClassStudents() {
        when(authContextService.resolveSchoolId(4L)).thenReturn(4L);
        when(examSetupRepository.findByIdAndSchoolId(4L, 4L)).thenReturn(Optional.of(examSetup));

        com.school.erp.entity.exam.ExamApplicability appClass10 = new com.school.erp.entity.exam.ExamApplicability();
        appClass10.setSchoolClass(schoolClass10);
        when(examApplicabilityRepository.findBySchoolIdAndExamSetupId(4L, 4L)).thenReturn(List.of(appClass10));
        when(studentRepository.findBySchoolIdAndSchoolClassId(4L, 10L)).thenReturn(List.of(student1));
        when(examAdmitCardRepository.findBySchoolIdAndExamSetupId(4L, 4L)).thenReturn(List.of());

        Page<ExamAdmitCard> mockPage = new PageImpl<>(List.of(), PageRequest.of(0, 10), 0);
        when(examAdmitCardRepository.filterAdmitCards(eq(4L), eq(4L), isNull(), isNull(), isNull(), any()))
                .thenReturn(mockPage);

        examAdmitCardService.filterAdmitCards(4L, 4L, null, null, null, PageRequest.of(0, 10));

        // Verifies that only applicable class 10 is synced, not findBySchoolId
        verify(studentRepository).findBySchoolIdAndSchoolClassId(4L, 10L);
        verify(studentRepository, never()).findBySchoolId(4L);
    }

    @Test
    void getStats_WithClassId_ReturnsClassFilteredCounts() {
        when(authContextService.resolveSchoolId(4L)).thenReturn(4L);
        when(examSetupRepository.findByIdAndSchoolId(4L, 4L)).thenReturn(Optional.of(examSetup));
        when(studentRepository.findBySchoolIdAndSchoolClassId(4L, 10L)).thenReturn(List.of(student1));

        when(examAdmitCardRepository.countBySchoolIdAndExamSetupIdAndSchoolClassId(4L, 4L, 10L)).thenReturn(1L);
        when(examAdmitCardRepository.countBySchoolIdAndExamSetupIdAndSchoolClassIdAndStatus(4L, 4L, 10L, "GENERATED")).thenReturn(1L);
        when(examAdmitCardRepository.countBySchoolIdAndExamSetupIdAndSchoolClassIdAndStatus(4L, 4L, 10L, "PENDING")).thenReturn(0L);
        when(examAdmitCardRepository.countBySchoolIdAndExamSetupIdAndSchoolClassIdAndStatus(4L, 4L, 10L, "RELEASED")).thenReturn(0L);

        AdmitCardStatsResponse stats = examAdmitCardService.getStats(4L, 4L, 10L);

        assertNotNull(stats);
        assertEquals(1L, stats.getTotalStudents());
        assertEquals(1L, stats.getGeneratedCount());
        assertEquals(0L, stats.getPendingCount());
        assertEquals(0L, stats.getReleasedCount());
    }

    @Test
    void generateAdmitCards_GeneratesWithUniqueCardNumber() {
        when(authContextService.resolveSchoolId(4L)).thenReturn(4L);
        when(examSetupRepository.findByIdAndSchoolId(4L, 4L)).thenReturn(Optional.of(examSetup));
        when(studentRepository.findAllById(List.of(16L))).thenReturn(List.of(student1));
        when(schoolRepository.findById(4L)).thenReturn(Optional.of(school));
        when(examAdmitCardRepository.findBySchoolIdAndExamSetupId(4L, 4L)).thenReturn(List.of());
        when(sectionRepository.findAllById(any())).thenReturn(List.of(sectionA));
        when(examAdmitCardRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));

        GenerateAdmitCardRequest req = new GenerateAdmitCardRequest();
        req.setExamSetupId(4L);
        req.setStudentIds(List.of(16L));

        List<AdmitCardRosterItemResponse> responses = examAdmitCardService.generateAdmitCards(4L, req);

        assertNotNull(responses);
        assertEquals(1, responses.size());
        assertEquals("GENERATED", responses.get(0).getStatus());
        assertEquals("AC-4-4-ADM-16", responses.get(0).getCardNumber());
    }

    @Test
    void generateAdmitCards_UnpaidStudent_ThrowsBadRequest() {
        when(authContextService.resolveSchoolId(4L)).thenReturn(4L);
        when(examSetupRepository.findByIdAndSchoolId(4L, 4L)).thenReturn(Optional.of(examSetup));
        when(studentRepository.findAllById(List.of(16L))).thenReturn(List.of(student1));
        when(feeDueRepository.findStudentIdsWithUnpaidDueOnOrBefore(eq(List.of(16L)), any()))
                .thenReturn(List.of(16L));

        GenerateAdmitCardRequest req = new GenerateAdmitCardRequest();
        req.setExamSetupId(4L);
        req.setStudentIds(List.of(16L));

        assertThrows(BadRequestException.class, () -> examAdmitCardService.generateAdmitCards(4L, req));
        verify(examAdmitCardRepository, never()).saveAll(any());
    }

    @Test
    void autoGenerateForStudentIfFeesPaid_PaidStudent_CreatesGeneratedCard() {
        FeeDue paidDue = new FeeDue();
        paidDue.setAmount(java.math.BigDecimal.valueOf(5000));
        paidDue.setPaidAmount(java.math.BigDecimal.valueOf(5000));
        paidDue.setDiscountAmount(java.math.BigDecimal.ZERO);

        when(feeDueRepository.findByStudentIdAndSchoolIdOrderByDueDateAsc(16L, 4L)).thenReturn(List.of(paidDue));
        when(studentRepository.findById(16L)).thenReturn(Optional.of(student1));
        when(sectionRepository.findById(6L)).thenReturn(Optional.of(sectionA));
        when(examSetupRepository.findBySchoolIdOrderByOrderNoAsc(4L)).thenReturn(List.of(examSetup));
        when(examApplicabilityRepository.findBySchoolIdAndExamSetupId(4L, 4L)).thenReturn(List.of());
        when(examAdmitCardRepository.findBySchoolIdAndExamSetupIdAndStudentId(4L, 4L, 16L)).thenReturn(Optional.empty());
        when(examAdmitCardRepository.save(any(ExamAdmitCard.class))).thenAnswer(inv -> inv.getArgument(0));

        int created = examAdmitCardService.autoGenerateForStudentIfFeesPaid(4L, 16L);

        assertEquals(1, created);
        verify(examAdmitCardRepository).save(argThat(card ->
                "GENERATED".equals(card.getStatus()) && "AC-4-4-ADM-16".equals(card.getCardNumber())));
    }

    @Test
    void filterAdmitCards_UnpaidStudent_DoesNotCreateOrKeepAdmitCard() {
        when(authContextService.resolveSchoolId(4L)).thenReturn(4L);
        when(examSetupRepository.findByIdAndSchoolId(4L, 4L)).thenReturn(Optional.of(examSetup));
        when(studentRepository.findBySchoolId(4L)).thenReturn(List.of(student1, student2));
        when(feeDueRepository.findStudentIdsWithUnpaidDueOnOrBefore(eq(List.of(16L, 12L)), any()))
                .thenReturn(List.of(12L));
        when(examAdmitCardRepository.findBySchoolIdAndExamSetupId(4L, 4L)).thenReturn(List.of());
        when(sectionRepository.findAllById(any())).thenReturn(List.of(sectionA));
        when(examAdmitCardRepository.filterAdmitCards(eq(4L), eq(4L), isNull(), isNull(), isNull(), any()))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 10), 0));

        examAdmitCardService.filterAdmitCards(4L, 4L, null, null, null, PageRequest.of(0, 10));

        @SuppressWarnings("unchecked")
        org.mockito.ArgumentCaptor<List<ExamAdmitCard>> captor = org.mockito.ArgumentCaptor.forClass(List.class);
        verify(examAdmitCardRepository).saveAll(captor.capture());
        assertEquals(1, captor.getValue().size());
        assertEquals(16L, captor.getValue().get(0).getStudent().getId());
        assertEquals("GENERATED", captor.getValue().get(0).getStatus());
    }

    @Test
    void releaseAllCards_DelegatesToRepository() {
        when(authContextService.resolveSchoolId(4L)).thenReturn(4L);
        when(examSetupRepository.findByIdAndSchoolId(4L, 4L)).thenReturn(Optional.of(examSetup));
        when(examAdmitCardRepository.releaseAllGeneratedCards(eq(4L), eq(4L), any())).thenReturn(5);

        int released = examAdmitCardService.releaseAllCards(4L, 4L);

        assertEquals(5, released);
    }

    private void stubPreviewDependencies() {
        when(authContextService.resolveSchoolId(4L)).thenReturn(4L);
        when(studentRepository.findById(16L)).thenReturn(Optional.of(student1));
        when(examSetupRepository.findByIdAndSchoolId(4L, 4L)).thenReturn(Optional.of(examSetup));
        when(schoolRepository.findById(4L)).thenReturn(Optional.of(school));
        when(sectionRepository.findById(6L)).thenReturn(Optional.of(sectionA));
    }

    @Test
    void getPreview_WhenNoCardRecord_ReturnsPendingStatus() {
        stubPreviewDependencies();
        when(examAdmitCardRepository.findBySchoolIdAndExamSetupIdAndStudentId(4L, 4L, 16L)).thenReturn(Optional.empty());

        var preview = examAdmitCardService.getPreview(4L, 4L, 16L);

        assertEquals("PENDING", preview.getStatus());
        assertNull(preview.getGeneratedAt());
    }

    @Test
    void getPreview_WhenCardPending_ReturnsPendingStatus() {
        stubPreviewDependencies();
        ExamAdmitCard card = new ExamAdmitCard();
        card.setStatus("PENDING");
        card.setCardNumber("AC-4-4-ADM-16");
        when(examAdmitCardRepository.findBySchoolIdAndExamSetupIdAndStudentId(4L, 4L, 16L)).thenReturn(Optional.of(card));

        var preview = examAdmitCardService.getPreview(4L, 4L, 16L);

        assertEquals("PENDING", preview.getStatus());
    }

    @Test
    void getPreview_WhenCardGenerated_ReturnsGeneratedStatus() {
        stubPreviewDependencies();
        ExamAdmitCard card = new ExamAdmitCard();
        card.setStatus("GENERATED");
        card.setCardNumber("AC-4-4-ADM-16");
        card.setGeneratedAt(java.time.LocalDateTime.of(2026, 10, 1, 10, 0));
        when(examAdmitCardRepository.findBySchoolIdAndExamSetupIdAndStudentId(4L, 4L, 16L)).thenReturn(Optional.of(card));

        var preview = examAdmitCardService.getPreview(4L, 4L, 16L);

        assertEquals("GENERATED", preview.getStatus());
        assertEquals("AC-4-4-ADM-16", preview.getCardNumber());
        assertNotNull(preview.getGeneratedAt());
    }

    @Test
    void resolveDefaultExamSetupId_PrefersExamWithScheduleForStudentClass() {
        ExamSetup first = new ExamSetup();
        first.setId(1L);
        ExamSetup second = new ExamSetup();
        second.setId(2L);
        when(authContextService.resolveSchoolId(4L)).thenReturn(4L);
        when(examSetupRepository.findBySchoolIdOrderByOrderNoAsc(4L)).thenReturn(List.of(first, second));
        when(examScheduleRepository.findBySchoolIdAndExamSetupIdAndSchoolClassIdOrderByExamDateAscStartTimeAsc(4L, 1L, 10L))
                .thenReturn(List.of());
        when(examScheduleRepository.findBySchoolIdAndExamSetupIdAndSchoolClassIdOrderByExamDateAscStartTimeAsc(4L, 2L, 10L))
                .thenReturn(List.of(new com.school.erp.entity.exam.ExamSchedule()));

        assertEquals(2L, examAdmitCardService.resolveDefaultExamSetupId(4L, student1));
    }

}
