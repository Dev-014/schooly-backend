package com.school.erp.service.academic;

import com.school.erp.repository.academic.SchoolClassRepository;
import com.school.erp.repository.academic.SubjectRepository;
import com.school.erp.repository.academic.AcademicYearRepository;
import com.school.erp.repository.academic.ClassTeacherAssignmentRepository;
import com.school.erp.repository.academic.SectionRepository;
import com.school.erp.repository.academic.ClassSubjectAssignmentRepository;
import com.school.erp.repository.hr.StaffRepository;
import com.school.erp.entity.academic.SchoolClass;
import com.school.erp.entity.academic.Section;
import com.school.erp.entity.academic.AcademicYear;
import com.school.erp.entity.academic.Subject;
import com.school.erp.entity.hr.Staff;
import com.school.erp.entity.superadmin.School;
import com.school.erp.dto.academic.ClassTeacherAssignmentRequest;
import com.school.erp.dto.academic.AcademicYearRequest;
import com.school.erp.dto.academic.ClassSubjectAssignmentRequest;
import com.school.erp.repository.superadmin.SchoolRepository;
import com.school.erp.controller.academic.SchoolClassController;
import com.school.erp.security.AuthContextService;
import com.school.erp.service.superadmin.EntitlementService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class AcademicDemandSearchTest {
    @Test
    void appendingSubjectDoesNotDeleteOtherCurriculumAssignments() {
        var auth = mock(AuthContextService.class);
        var entitlements = mock(EntitlementService.class);
        var schools = mock(SchoolRepository.class);
        var classes = mock(SchoolClassRepository.class);
        var sections = mock(SectionRepository.class);
        var years = mock(AcademicYearRepository.class);
        var subjects = mock(SubjectRepository.class);
        var assignments = mock(ClassSubjectAssignmentRepository.class);
        when(auth.resolveSchoolId(4L)).thenReturn(4L);
        var school = new School(); school.setId(4L);
        var schoolClass = new SchoolClass(); schoolClass.setId(3L); schoolClass.setName("Grade 3");
        var section = new Section(); section.setId(5L); section.setName("A"); section.setSchoolClass(schoolClass);
        var year = new AcademicYear(); year.setId(2L); year.setName("2026");
        var subject = new Subject(); subject.setId(7L); subject.setName("Art");
        when(schools.findById(4L)).thenReturn(java.util.Optional.of(school));
        when(classes.findByIdAndSchoolId(3L, 4L)).thenReturn(java.util.Optional.of(schoolClass));
        when(years.findByIdAndSchoolId(2L, 4L)).thenReturn(java.util.Optional.of(year));
        when(sections.findBySchoolIdAndSchoolClassId(4L, 3L)).thenReturn(List.of(section));
        when(subjects.findByIdAndSchoolId(7L, 4L)).thenReturn(java.util.Optional.of(subject));
        when(assignments.save(any())).thenAnswer(call -> call.getArgument(0));
        var service = new AcademicService(years, sections, subjects, null, schools, classes, auth, entitlements, null, null, null, assignments, null, null, null, null);
        var request = new ClassSubjectAssignmentRequest(4L, 3L, null, 2L, List.of(new ClassSubjectAssignmentRequest.SubjectEntry(7L, "CO_CURRICULAR")));
        org.junit.jupiter.api.Assertions.assertEquals(1, service.appendSubjectsToClass(request).size());
        verify(assignments, never()).delete(any());
        verify(assignments, never()).findBySchoolIdAndSchoolClassIdAndAcademicYearId(anyLong(), anyLong(), anyLong());
    }
    @Test
    void academicSessionSearchUsesSchoolScopedNameAndDisplayName() {
        var years = mock(AcademicYearRepository.class);
        var auth = mock(AuthContextService.class);
        var entitlements = mock(EntitlementService.class);
        when(auth.resolveSchoolId(4L)).thenReturn(4L);
        when(years.findBySchoolIdAndNameContainingIgnoreCaseOrSchoolIdAndDisplayNameContainingIgnoreCase(4L, "2026", 4L, "2026")).thenReturn(List.of());
        var service = new AcademicService(years, null, null, null, null, null, auth, entitlements, null, null, null, null, null, null, null, null);
        assertTrue(service.searchAcademicYears(4L, " 2026 ").isEmpty());
        verify(years).findBySchoolIdAndNameContainingIgnoreCaseOrSchoolIdAndDisplayNameContainingIgnoreCase(4L, "2026", 4L, "2026");
        verify(years, never()).findBySchoolId(anyLong());
    }

    @Test
    void sessionCreationRejectsAnEndDateBeforeTheStartDate() {
        var auth = mock(AuthContextService.class);
        var entitlements = mock(EntitlementService.class);
        when(auth.resolveSchoolId(4L)).thenReturn(4L);
        var service = new AcademicService(null, null, null, null, null, null, auth, entitlements, null, null, null, null, null, null, null, null);
        var request = new AcademicYearRequest(4L, "2027", "2027", java.time.LocalDate.of(2027, 4, 1), java.time.LocalDate.of(2027, 3, 31), "INACTIVE");
        assertThrows(com.school.erp.exception.BadRequestException.class, () -> service.createAcademicYear(request));
    }
    @Test
    void classTeacherAssignmentRejectsASectionFromAnotherClass() {
        var auth = mock(AuthContextService.class);
        var entitlements = mock(EntitlementService.class);
        var schools = mock(SchoolRepository.class);
        var classes = mock(SchoolClassRepository.class);
        var sections = mock(SectionRepository.class);
        var staff = mock(StaffRepository.class);
        when(auth.resolveSchoolId(4L)).thenReturn(4L);
        var school = new School(); school.setId(4L);
        var chosenClass = new SchoolClass(); chosenClass.setId(3L);
        var otherClass = new SchoolClass(); otherClass.setId(9L);
        var section = new Section(); section.setId(5L); section.setSchoolClass(otherClass);
        when(schools.findById(4L)).thenReturn(java.util.Optional.of(school));
        when(staff.findByIdAndSchoolId(7L, 4L)).thenReturn(java.util.Optional.of(new Staff()));
        when(classes.findByIdAndSchoolId(3L, 4L)).thenReturn(java.util.Optional.of(chosenClass));
        when(sections.findByIdAndSchoolId(5L, 4L)).thenReturn(java.util.Optional.of(section));
        var service = new AcademicService(null, sections, null, null, schools, classes, auth, entitlements, null, staff, null, null, null, null, null, null);
        assertThrows(com.school.erp.exception.BadRequestException.class, () -> service.assignClassTeacher(new ClassTeacherAssignmentRequest(4L, 7L, 3L, 5L, 2L, null)));
    }
    @Test
    void classAssignmentSearchUsesChosenSessionClassAndSection() {
        var assignments = mock(ClassTeacherAssignmentRepository.class);
        var auth = mock(AuthContextService.class);
        var entitlements = mock(EntitlementService.class);
        when(auth.resolveSchoolId(4L)).thenReturn(4L);
        when(assignments.findBySchoolIdAndAcademicYearIdAndSchoolClassIdAndSectionId(4L, 8L, 3L, 2L)).thenReturn(List.of());
        var service = new AcademicService(null, null, null, null, null, null, auth, entitlements, assignments, null, null, null, null, null, null, null);
        assertTrue(service.getClassTeacherAssignments(4L, 8L, 3L, 2L).isEmpty());
        verify(assignments).findBySchoolIdAndAcademicYearIdAndSchoolClassIdAndSectionId(4L, 8L, 3L, 2L);
        verify(assignments, never()).findBySchoolIdAndAcademicYearId(anyLong(), anyLong());
    }
    @Test
    void classControllerForwardsSearchAndRetainsUnfilteredCompatibility() {
        var service = mock(SchoolClassService.class);
        when(service.searchClasses(4L, "Grade")).thenReturn(List.of());
        when(service.getAllClasses(4L)).thenReturn(List.of());
        var controller = new SchoolClassController(service);
        controller.getAllClasses(4L, "Grade");
        controller.getAllClasses(4L, null);
        verify(service).searchClasses(4L, "Grade");
        verify(service).getAllClasses(4L);
    }
    @Test
    void classSearchUsesResolvedSchoolAndTrimmedName() {
        var classes = mock(SchoolClassRepository.class);
        var auth = mock(AuthContextService.class);
        when(auth.resolveSchoolId(4L)).thenReturn(4L);
        when(classes.findBySchoolIdAndNameContainingIgnoreCase(4L, "Grade 3")).thenReturn(List.of());
        var service = new SchoolClassService(classes, mock(SchoolRepository.class), auth);

        assertTrue(service.searchClasses(4L, "  Grade 3  ").isEmpty());
        verify(classes).findBySchoolIdAndNameContainingIgnoreCase(4L, "Grade 3");
        verify(classes, never()).findBySchoolId(anyLong());
    }

    @Test
    void subjectSearchUsesResolvedSchoolAndOptionalGrade() {
        var subjects = mock(SubjectRepository.class);
        var auth = mock(AuthContextService.class);
        var entitlements = mock(EntitlementService.class);
        when(auth.resolveSchoolId(4L)).thenReturn(4L);
        when(subjects.findBySchoolIdAndGradeLevelAndNameContainingIgnoreCase(4L, "10", "Physics")).thenReturn(List.of());
        var service = new AcademicService(null, null, subjects, null, null, null, auth, entitlements, null, null, null, null, null, null, null, null);

        assertTrue(service.getSubjects(4L, "10", " Physics ").isEmpty());
        verify(entitlements).enforceModuleAccess(4L, "ACADEMICS");
        verify(subjects).findBySchoolIdAndGradeLevelAndNameContainingIgnoreCase(4L, "10", "Physics");
        verify(subjects, never()).findBySchoolId(anyLong());
    }
}
