package com.school.erp.service;

import com.school.erp.dto.academic.BulkTimetableRequest;
import com.school.erp.dto.academic.TimetableEntryRequest;
import com.school.erp.dto.academic.TimetableEntryResponse;
import com.school.erp.entity.academic.AcademicYear;
import com.school.erp.entity.academic.ClassSubjectAssignment;
import com.school.erp.entity.academic.SchoolClass;
import com.school.erp.entity.academic.Subject;
import com.school.erp.entity.academic.TimetableEntry;
import com.school.erp.entity.academic.TimetablePeriod;
import com.school.erp.entity.auth.UserAssignment;
import com.school.erp.entity.auth.UserRole;
import com.school.erp.entity.superadmin.School;
import com.school.erp.exception.ForbiddenException;
import com.school.erp.exception.ResourceNotFoundException;
import com.school.erp.repository.academic.*;
import com.school.erp.repository.auth.UserAssignmentRepository;
import com.school.erp.repository.hr.StaffRepository;
import com.school.erp.repository.superadmin.SchoolRepository;
import com.school.erp.security.AuthContextService;
import com.school.erp.security.AuthenticatedUser;
import com.school.erp.service.academic.AcademicService;
import com.school.erp.service.superadmin.EntitlementService;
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
class AcademicServiceTimetableTest {

    @Mock private TimetableEntryRepository timetableEntryRepository;
    @Mock private TimetablePeriodRepository periodRepository;
    @Mock private SubjectRepository subjectRepository;
    @Mock private StaffRepository staffRepository;
    @Mock private SchoolClassRepository classRepository;
    @Mock private SectionRepository sectionRepository;
    @Mock private AcademicYearRepository academicYearRepository;
    @Mock private SchoolRepository schoolRepository;
    @Mock private AuthContextService authContextService;
    @Mock private EntitlementService entitlementService;
    @Mock private ClassTeacherAssignmentRepository assignmentRepository;
    @Mock private ClassSubjectAssignmentRepository classSubjectAssignmentRepository;
    @Mock private UserAssignmentRepository userAssignmentRepository;

    @InjectMocks
    private AcademicService academicService;

    private School school;
    private SchoolClass schoolClass;
    private AcademicYear academicYear;
    private TimetablePeriod period;

    @BeforeEach
    void setUp() {
        school = new School();
        school.setId(1L);

        schoolClass = new SchoolClass();
        schoolClass.setId(1L);

        academicYear = new AcademicYear();
        academicYear.setId(1L);

        period = new TimetablePeriod();
        period.setId(1L);
        period.setPeriodNumber(1);
        period.setName("Period 1");
        period.setStartTime("08:30");
        period.setEndTime("09:15");
        period.setIsBreak(false);
    }

    @Test
    void subjectDirectoryUsesClassAssignmentsWithoutRequiringATimetable() {
        Subject mathematics = new Subject();
        mathematics.setId(10L);
        mathematics.setName("Mathematics");

        ClassSubjectAssignment assignment = new ClassSubjectAssignment();
        assignment.setSubject(mathematics);
        assignment.setSchoolClass(schoolClass);
        assignment.setAcademicYear(academicYear);

        Subject unassignedSubject = new Subject();
        unassignedSubject.setId(11L);
        TimetableEntry leftoverEntry = new TimetableEntry();
        leftoverEntry.setSubject(unassignedSubject);
        leftoverEntry.setSchoolClass(schoolClass);
        leftoverEntry.setAcademicYear(academicYear);

        UserAssignment oldTeacher = new UserAssignment();
        oldTeacher.setClassId(1L);
        oldTeacher.setSubjectId(10L);
        oldTeacher.setAcademicSessionId(2L);

        when(authContextService.resolveSchoolId(1L)).thenReturn(1L);
        when(classSubjectAssignmentRepository.findBySchoolIdAndSchoolClassIdAndAcademicYearId(1L, 1L, 1L))
                .thenReturn(List.of(assignment));
        when(timetableEntryRepository.findBySchoolIdAndSchoolClassIdAndAcademicYearId(1L, 1L, 1L))
                .thenReturn(List.of(leftoverEntry));
        when(userAssignmentRepository.findBySchoolIdAndAssignmentTypeAndIsActiveTrue(1L, "subject_teacher"))
                .thenReturn(List.of(oldTeacher));

        var directory = academicService.getSubjectDirectory(1L, 1L, 1L);

        assertEquals(1, directory.size());
        assertEquals(10L, directory.get(0).subjectId());
        assertEquals(1L, directory.get(0).classId());
        assertNull(directory.get(0).teacherId());
        verifyNoInteractions(subjectRepository);
        verify(timetableEntryRepository, never()).findBySchoolId(any());
    }

    @Test
    void saveTimetableGrid_ShouldSaveSuccessfully() {
        TimetableEntryRequest req = new TimetableEntryRequest(1L, 1L, null, 1L, "MONDAY", 1L, null, null, "101");
        BulkTimetableRequest request = new BulkTimetableRequest(1L, 1L, null, 1L, List.of(req));

        when(authContextService.resolveSchoolId(1L)).thenReturn(1L);
        when(schoolRepository.findById(1L)).thenReturn(Optional.of(school));
        when(classRepository.findByIdAndSchoolId(1L, 1L)).thenReturn(Optional.of(schoolClass));
        when(academicYearRepository.findByIdAndSchoolId(1L, 1L)).thenReturn(Optional.of(academicYear));
        when(periodRepository.findById(1L)).thenReturn(Optional.of(period));
        
        when(timetableEntryRepository.findBySchoolIdAndSchoolClassIdAndSectionIdAndAcademicYearIdAndDayOfWeekAndPeriodId(
                1L, 1L, null, 1L, "MONDAY", 1L)).thenReturn(Optional.empty());

        TimetableEntry savedEntry = new TimetableEntry();
        savedEntry.setId(1L);
        savedEntry.setSchool(school);
        savedEntry.setSchoolClass(schoolClass);
        savedEntry.setAcademicYear(academicYear);
        savedEntry.setPeriod(period);
        savedEntry.setDayOfWeek("MONDAY");
        
        when(timetableEntryRepository.save(any())).thenReturn(savedEntry);

        List<TimetableEntryResponse> responses = academicService.saveTimetableGrid(request);
        assertNotNull(responses);
        assertEquals(1, responses.size());
        assertEquals(1L, responses.get(0).id());
        verify(timetableEntryRepository, times(1)).save(any());
    }

    @Test
    void saveTimetableGrid_WhenStudentRole_ShouldThrowForbiddenException() {
        TimetableEntryRequest req = new TimetableEntryRequest(1L, 1L, null, 1L, "MONDAY", 1L, null, null, "101");
        BulkTimetableRequest request = new BulkTimetableRequest(1L, 1L, null, 1L, List.of(req));

        when(authContextService.resolveSchoolId(1L)).thenReturn(1L);
        when(authContextService.getCurrentUserOrNull())
                .thenReturn(new AuthenticatedUser(100L, 1L, UserRole.STUDENT));

        ForbiddenException ex = assertThrows(ForbiddenException.class, () ->
                academicService.saveTimetableGrid(request)
        );
        assertTrue(ex.getMessage().contains("Students and parents cannot edit timetables"));
    }

    @Test
    void saveTimetableGrid_WhenTeacherNotAssignedToClass_ShouldThrowForbiddenException() {
        TimetableEntryRequest req = new TimetableEntryRequest(1L, 1L, null, 1L, "MONDAY", 1L, null, null, "101");
        BulkTimetableRequest request = new BulkTimetableRequest(1L, 1L, null, 1L, List.of(req));

        when(authContextService.resolveSchoolId(1L)).thenReturn(1L);
        when(authContextService.getCurrentUserOrNull())
                .thenReturn(new AuthenticatedUser(5L, 1L, UserRole.TEACHER));

        // Teacher has no assignments for class 1
        when(staffRepository.findByUserId(5L)).thenReturn(Optional.empty());
        when(userAssignmentRepository.findBySchoolIdAndUserIdAndAssignmentTypeAndIsActiveTrue(any(), any(), any()))
                .thenReturn(List.of());

        ForbiddenException ex = assertThrows(ForbiddenException.class, () ->
                academicService.saveTimetableGrid(request)
        );
        assertTrue(ex.getMessage().contains("Only the assigned Class Teacher"));
    }

    @Test
    void deleteTimetableEntry_ShouldDeleteSuccessfully() {
        TimetableEntry entry = new TimetableEntry();
        entry.setId(1L);
        entry.setSchool(school);

        when(authContextService.resolveSchoolId(1L)).thenReturn(1L);
        when(timetableEntryRepository.findById(1L)).thenReturn(Optional.of(entry));

        academicService.deleteTimetableEntry(1L, 1L);

        verify(timetableEntryRepository).delete(entry);
    }

    @Test
    void assignSubjectsToClass_WhenNoSectionProvided_ShouldPropagateToAllClassSections() {
        com.school.erp.entity.academic.Section secA = new com.school.erp.entity.academic.Section();
        secA.setId(10L);
        secA.setName("A");
        secA.setSchoolClass(schoolClass);

        com.school.erp.entity.academic.Section secB = new com.school.erp.entity.academic.Section();
        secB.setId(11L);
        secB.setName("B");
        secB.setSchoolClass(schoolClass);

        com.school.erp.entity.academic.Subject math = new com.school.erp.entity.academic.Subject();
        math.setId(100L);
        math.setName("Mathematics");
        math.setCode("MAT-101");

        when(authContextService.resolveSchoolId(1L)).thenReturn(1L);
        when(schoolRepository.findById(1L)).thenReturn(Optional.of(school));
        when(classRepository.findByIdAndSchoolId(1L, 1L)).thenReturn(Optional.of(schoolClass));
        when(academicYearRepository.findByIdAndSchoolId(1L, 1L)).thenReturn(Optional.of(academicYear));
        when(sectionRepository.findBySchoolIdAndSchoolClassId(1L, 1L)).thenReturn(List.of(secA, secB));
        when(classSubjectAssignmentRepository.findBySchoolIdAndSchoolClassIdAndAcademicYearId(1L, 1L, 1L))
                .thenReturn(List.of());
        when(subjectRepository.findByIdAndSchoolId(100L, 1L)).thenReturn(Optional.of(math));
        when(classSubjectAssignmentRepository.findBySchoolIdAndSchoolClassIdAndSectionIdAndSubjectIdAndAcademicYearId(
                eq(1L), eq(1L), anyLong(), eq(100L), eq(1L))).thenReturn(Optional.empty());

        when(classSubjectAssignmentRepository.save(any())).thenAnswer(inv -> {
            com.school.erp.entity.academic.ClassSubjectAssignment csa = inv.getArgument(0);
            csa.setId(csa.getSection() != null ? csa.getSection().getId() : 1L);
            return csa;
        });

        com.school.erp.dto.academic.ClassSubjectAssignmentRequest req =
                new com.school.erp.dto.academic.ClassSubjectAssignmentRequest(
                        1L, 1L, null, 1L,
                        List.of(new com.school.erp.dto.academic.ClassSubjectAssignmentRequest.SubjectEntry(100L, "CORE"))
                );

        var responses = academicService.assignSubjectsToClass(req);
        assertEquals(2, responses.size());
        verify(classSubjectAssignmentRepository, times(2)).save(any());
    }
}
