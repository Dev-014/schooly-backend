package com.school.erp.service.student;

import com.school.erp.dto.academic.ClassTeacherAssignmentResponse;
import com.school.erp.dto.academic.ClassSubjectAssignmentResponse;
import com.school.erp.dto.file.FileResponseDto;
import com.school.erp.dto.student.StudentLeaveRequest;
import com.school.erp.enums.file.FileCategory;
import com.school.erp.enums.file.FileEntityType;
import com.school.erp.enums.file.FileStatus;
import com.school.erp.exception.ConflictException;
import com.school.erp.dto.student.StudentLeaveResponse;
import com.school.erp.entity.academic.SchoolClass;
import com.school.erp.entity.auth.UserRole;
import com.school.erp.entity.student.Student;
import com.school.erp.entity.student.StudentLeave;
import com.school.erp.entity.superadmin.School;
import com.school.erp.exception.ForbiddenException;
import com.school.erp.repository.student.StudentLeaveRepository;
import com.school.erp.repository.student.StudentRepository;
import com.school.erp.repository.student.StudentParentRepository;
import com.school.erp.entity.student.StudentParent;
import com.school.erp.service.auth.AuthorizationService;
import com.school.erp.repository.superadmin.SchoolRepository;
import com.school.erp.security.AuthContextHolder;
import com.school.erp.security.AuthContextService;
import com.school.erp.security.AuthenticatedUser;
import com.school.erp.service.academic.AcademicService;
import com.school.erp.service.file.FileManagementService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class StudentLeaveServiceTest {

    @Mock
    private StudentLeaveRepository leaveRepository;

    @Mock
    private StudentRepository studentRepository;

    @Mock
    private SchoolRepository schoolRepository;

    @Mock
    private AuthContextService authContextService;

    @Mock
    private AcademicService academicService;

    @Mock
    private StudentParentRepository studentParentRepository;

    @Mock
    private AuthorizationService authorizationService;

    @Mock
    private FileManagementService fileManagementService;

    @InjectMocks
    private StudentLeaveService leaveService;

    private School school;
    private SchoolClass class10;
    private SchoolClass class7;
    private Student student10;
    private Student student7;
    private StudentLeave leave10;
    private StudentLeave leave7;

    @Test
    void replaceAttachmentChangesOnlyTheSelectedLeaveAttachment() {
        UUID previous = UUID.randomUUID();
        UUID replacement = UUID.randomUUID();
        leave10.setAttachmentFileId(previous);
        leave10.setAttachmentUrl("/legacy-link");
        leave10.setReply("Existing remark");
        leave7.setAttachmentFileId(previous);
        when(authContextService.resolveSchoolId(1L)).thenReturn(1L);
        when(leaveRepository.findByIdAndSchoolId(leave10.getId(), 1L)).thenReturn(Optional.of(leave10));
        when(fileManagementService.getFileMetadata(replacement)).thenReturn(new FileResponseDto(
                replacement, 1L, "support.pdf", "application/pdf", "pdf", 100L, FileStatus.ACTIVE,
                "support.pdf", FileCategory.OTHER, FileEntityType.STUDENT, student10.getId(), 0, 1L, null));
        when(leaveRepository.save(leave10)).thenReturn(leave10);

        StudentLeaveResponse result = leaveService.replaceAttachment(leave10.getId(), 1L, previous, replacement);

        assertEquals(replacement, result.attachmentFileId());
        assertEquals("support.pdf", result.attachmentFileName());
        assertNull(result.attachmentUrl());
        assertEquals("PENDING", result.status());
        assertEquals("Existing remark", result.reply());
        assertEquals(previous, leave7.getAttachmentFileId());
    }

    @Test
    void replaceAttachmentRejectsStalePreviousFileId() {
        UUID previous = UUID.randomUUID();
        leave10.setAttachmentFileId(previous);
        when(authContextService.resolveSchoolId(1L)).thenReturn(1L);
        when(leaveRepository.findByIdAndSchoolId(leave10.getId(), 1L)).thenReturn(Optional.of(leave10));

        assertThrows(ConflictException.class,
                () -> leaveService.replaceAttachment(leave10.getId(), 1L, UUID.randomUUID(), UUID.randomUUID()));
        assertEquals(previous, leave10.getAttachmentFileId());
        verifyNoInteractions(fileManagementService);
    }

    @BeforeEach
    void setUp() {
        school = new School();
        school.setId(1L);

        class10 = new SchoolClass();
        class10.setId(10L);
        class10.setName("Grade 10");

        class7 = new SchoolClass();
        class7.setId(7L);
        class7.setName("Grade 7");

        student10 = new Student();
        student10.setId(100L);
        student10.setFirstName("Atul");
        student10.setLastName("Yadav");
        student10.setSchool(school);
        student10.setSchoolClass(class10);
        student10.setSectionId(1L);

        student7 = new Student();
        student7.setId(107L);
        student7.setFirstName("Rahul");
        student7.setLastName("Sharma");
        student7.setSchool(school);
        student7.setSchoolClass(class7);
        student7.setSectionId(1L);

        leave10 = new StudentLeave();
        leave10.setId(1L);
        leave10.setSchool(school);
        leave10.setStudent(student10);
        leave10.setApplyDate(LocalDate.now());
        leave10.setFromDate(LocalDate.now().plusDays(1));
        leave10.setToDate(LocalDate.now().plusDays(2));
        leave10.setDays(2);
        leave10.setStatus("PENDING");

        leave7 = new StudentLeave();
        leave7.setId(2L);
        leave7.setSchool(school);
        leave7.setStudent(student7);
        leave7.setApplyDate(LocalDate.now());
        leave7.setFromDate(LocalDate.now().plusDays(1));
        leave7.setToDate(LocalDate.now().plusDays(3));
        leave7.setDays(3);
        leave7.setStatus("PENDING");
    }

    @AfterEach
    void tearDown() {
        AuthContextHolder.clear();
    }

    @Test
    void classLeaveLookupUsesRequestedSectionAndOverlappingDates() {
        LocalDate start = LocalDate.of(2026, 11, 1);
        LocalDate end = LocalDate.of(2026, 11, 30);
        when(authContextService.resolveSchoolId(1L)).thenReturn(1L);
        when(leaveRepository.findBySchoolIdAndStudentSchoolClassIdAndStudentSectionIdAndFromDateLessThanEqualAndToDateGreaterThanEqual(1L, 10L, 1L, end, start)).thenReturn(List.of(leave10));

        assertEquals(1, leaveService.getAllLeaves(1L, null, 10L, 1L, start, end).size());
        verify(leaveRepository, never()).findBySchoolId(1L);
    }

    @Test
    void parentCannotReadAnotherStudentsLeavesOrClassLeaves() {
        when(authContextService.resolveSchoolId(1L)).thenReturn(1L);
        when(authContextService.getCurrentUserOrNull()).thenReturn(new AuthenticatedUser(50L, 1L, UserRole.PARENT));
        StudentParent relation = new StudentParent();
        relation.setStudent(student10);
        when(studentParentRepository.findByIdParentUserId(50L)).thenReturn(List.of(relation));

        assertThrows(ForbiddenException.class, () -> leaveService.getAllLeaves(1L, 107L));
        assertThrows(ForbiddenException.class, () -> leaveService.getAllLeaves(1L, null, 10L, null, LocalDate.now(), LocalDate.now()));
        verifyNoInteractions(leaveRepository);
    }

    @Test
    void parentUnfilteredRequestReturnsOnlyLinkedChildLeaves() {
        when(authContextService.resolveSchoolId(1L)).thenReturn(1L);
        when(authContextService.getCurrentUserOrNull()).thenReturn(new AuthenticatedUser(50L, 1L, UserRole.PARENT));
        StudentParent relation = new StudentParent();
        relation.setStudent(student10);
        when(studentParentRepository.findByIdParentUserId(50L)).thenReturn(List.of(relation));
        when(leaveRepository.findBySchoolIdAndStudentId(1L, 100L)).thenReturn(List.of(leave10));

        assertEquals(1, leaveService.getAllLeaves(1L, null).size());
        verify(leaveRepository, never()).findBySchoolId(1L);
    }

    @Test
    void getAllLeaves_asTeacher_filtersLeavesByAssignedClass() {
        AuthenticatedUser teacherUser = new AuthenticatedUser(50L, 1L, UserRole.TEACHER);
        when(authContextService.resolveSchoolId(1L)).thenReturn(1L);
        when(authContextService.getCurrentUserOrNull()).thenReturn(teacherUser);
        when(leaveRepository.findBySchoolId(1L)).thenReturn(List.of(leave10, leave7));

        ClassTeacherAssignmentResponse assignment = new ClassTeacherAssignmentResponse(
                1L, 1L, 50L, "Teacher", "teacher@test.com", 10L, "Grade 10", 1L, "Section A", 1L, "2025-26", "ACTIVE"
        );
        when(academicService.getMyClassTeacherAssignments(1L)).thenReturn(List.of(assignment));

        List<StudentLeaveResponse> result = leaveService.getAllLeaves(1L, null);

        assertEquals(1, result.size());
        assertEquals("Atul Yadav", result.get(0).studentName());
        assertEquals(10L, result.get(0).classId());
    }

    @Test
    void getAllLeaves_asTeacher_excludesLeavesWhenOnlySubjectTeacher() {
        AuthenticatedUser teacherUser = new AuthenticatedUser(50L, 1L, UserRole.TEACHER);
        when(authContextService.resolveSchoolId(1L)).thenReturn(1L);
        when(authContextService.getCurrentUserOrNull()).thenReturn(teacherUser);
        when(leaveRepository.findBySchoolId(1L)).thenReturn(List.of(leave10, leave7));

        // Teacher has no class teacher assignment (only teaches a subject), so should not see student leaves
        when(academicService.getMyClassTeacherAssignments(1L)).thenReturn(List.of());

        List<StudentLeaveResponse> result = leaveService.getAllLeaves(1L, null);

        assertEquals(0, result.size());
    }

    @Test
    void updateLeave_asTeacher_outsideClass_throwsForbidden() {
        AuthenticatedUser teacherUser = new AuthenticatedUser(50L, 1L, UserRole.TEACHER);
        when(authContextService.resolveSchoolId(1L)).thenReturn(1L);
        when(authContextService.getCurrentUserOrNull()).thenReturn(teacherUser);
        when(leaveRepository.findByIdAndSchoolId(2L, 1L)).thenReturn(Optional.of(leave7));

        ClassTeacherAssignmentResponse assignment = new ClassTeacherAssignmentResponse(
                1L, 1L, 50L, "Teacher", "teacher@test.com", 10L, "Grade 10", 1L, "Section A", 1L, "2025-26", "ACTIVE"
        );
        when(academicService.getMyClassTeacherAssignments(1L)).thenReturn(List.of(assignment));

        StudentLeaveRequest req = new StudentLeaveRequest(
                1L, 107L, LocalDate.now(), LocalDate.now().plusDays(2), 2, "Trip", "APPROVED", "Approved"
        );

        assertThrows(ForbiddenException.class, () -> leaveService.updateLeave(2L, req));
    }

    @Test
    void updateLeave_asTeacher_inAssignedClass_succeeds() {
        AuthenticatedUser teacherUser = new AuthenticatedUser(50L, 1L, UserRole.TEACHER);
        when(authContextService.resolveSchoolId(1L)).thenReturn(1L);
        when(authContextService.getCurrentUserOrNull()).thenReturn(teacherUser);
        when(leaveRepository.findByIdAndSchoolId(1L, 1L)).thenReturn(Optional.of(leave10));
        when(leaveRepository.save(any(StudentLeave.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ClassTeacherAssignmentResponse assignment = new ClassTeacherAssignmentResponse(
                1L, 1L, 50L, "Teacher", "teacher@test.com", 10L, "Grade 10", 1L, "Section A", 1L, "2025-26", "ACTIVE"
        );
        when(academicService.getMyClassTeacherAssignments(1L)).thenReturn(List.of(assignment));

        StudentLeaveRequest req = new StudentLeaveRequest(
                1L, 100L, LocalDate.now(), LocalDate.now().plusDays(2), 2, "Medical", "APPROVED", "Approved"
        );

        StudentLeaveResponse resp = leaveService.updateLeave(1L, req);

        assertNotNull(resp);
        assertEquals("APPROVED", resp.status());
        assertEquals("Approved", resp.reply());
    }

    @Test
    void createLeave_asTeacher_inAssignedClass_succeeds() {
        AuthenticatedUser teacherUser = new AuthenticatedUser(50L, 1L, UserRole.TEACHER);
        when(authContextService.resolveSchoolId(1L)).thenReturn(1L);
        when(authContextService.getCurrentUserOrNull()).thenReturn(teacherUser);
        when(schoolRepository.findById(1L)).thenReturn(Optional.of(school));
        when(studentRepository.findById(100L)).thenReturn(Optional.of(student10));
        when(leaveRepository.save(any(StudentLeave.class))).thenAnswer(invocation -> {
            StudentLeave sl = invocation.getArgument(0);
            sl.setId(10L);
            return sl;
        });

        ClassTeacherAssignmentResponse assignment = new ClassTeacherAssignmentResponse(
                1L, 1L, 50L, "Teacher", "teacher@test.com", 10L, "Grade 10", 1L, "Section A", 1L, "2025-26", "ACTIVE"
        );
        when(academicService.getMyClassTeacherAssignments(1L)).thenReturn(List.of(assignment));

        StudentLeaveRequest req = new StudentLeaveRequest(
                1L, 100L, LocalDate.now().plusDays(1), LocalDate.now().plusDays(3), 2, "Medical", "PENDING", null
        );

        StudentLeaveResponse resp = leaveService.createLeave(req);
        assertNotNull(resp);
        assertEquals(10L, resp.id());
        assertEquals("Atul Yadav", resp.studentName());
        assertEquals(10L, resp.classId());
    }

    @Test
    void createLeave_asTeacher_outsideClass_throwsForbidden() {
        AuthenticatedUser teacherUser = new AuthenticatedUser(50L, 1L, UserRole.TEACHER);
        when(authContextService.resolveSchoolId(1L)).thenReturn(1L);
        when(authContextService.getCurrentUserOrNull()).thenReturn(teacherUser);
        when(schoolRepository.findById(1L)).thenReturn(Optional.of(school));
        when(studentRepository.findById(107L)).thenReturn(Optional.of(student7));

        ClassTeacherAssignmentResponse assignment = new ClassTeacherAssignmentResponse(
                1L, 1L, 50L, "Teacher", "teacher@test.com", 10L, "Grade 10", 1L, "Section A", 1L, "2025-26", "ACTIVE"
        );
        when(academicService.getMyClassTeacherAssignments(1L)).thenReturn(List.of(assignment));

        StudentLeaveRequest req = new StudentLeaveRequest(
                1L, 107L, LocalDate.now().plusDays(1), LocalDate.now().plusDays(3), 2, "Trip", "PENDING", null
        );

        assertThrows(ForbiddenException.class, () -> leaveService.createLeave(req));
    }
    @Test
    void deleteLeave_parentCanCancelLinkedChildPendingRequest() {
        when(authContextService.resolveSchoolId(1L)).thenReturn(1L);
        when(authContextService.requireCurrentUser()).thenReturn(new AuthenticatedUser(50L, 1L, UserRole.PARENT));
        when(leaveRepository.findByIdAndSchoolId(1L, 1L)).thenReturn(Optional.of(leave10));
        when(studentParentRepository.findByIdParentUserIdAndStudentId(50L, 100L)).thenReturn(Optional.of(new StudentParent()));
        leaveService.deleteLeave(1L, 1L);
        verify(leaveRepository).delete(leave10);
    }

    @Test
    void deleteLeave_parentCannotCancelUnrelatedChildRequest() {
        when(authContextService.resolveSchoolId(1L)).thenReturn(1L);
        when(authContextService.requireCurrentUser()).thenReturn(new AuthenticatedUser(50L, 1L, UserRole.PARENT));
        when(leaveRepository.findByIdAndSchoolId(1L, 1L)).thenReturn(Optional.of(leave10));
        when(studentParentRepository.findByIdParentUserIdAndStudentId(50L, 100L)).thenReturn(Optional.empty());
        assertThrows(ForbiddenException.class, () -> leaveService.deleteLeave(1L, 1L));
        verify(leaveRepository, never()).delete(any());
    }

    @Test
    void deleteLeave_parentCannotCancelReviewedRequest() {
        leave10.setStatus("APPROVED");
        when(authContextService.resolveSchoolId(1L)).thenReturn(1L);
        when(authContextService.requireCurrentUser()).thenReturn(new AuthenticatedUser(50L, 1L, UserRole.PARENT));
        when(leaveRepository.findByIdAndSchoolId(1L, 1L)).thenReturn(Optional.of(leave10));
        when(studentParentRepository.findByIdParentUserIdAndStudentId(50L, 100L)).thenReturn(Optional.of(new StudentParent()));
        assertThrows(ForbiddenException.class, () -> leaveService.deleteLeave(1L, 1L));
        verify(leaveRepository, never()).delete(any());
    }

    @Test
    void deleteLeave_studentCanCancelOwnPendingRequest() {
        student10.setUserId(50L);
        when(authContextService.resolveSchoolId(1L)).thenReturn(1L);
        when(authContextService.requireCurrentUser()).thenReturn(new AuthenticatedUser(50L, 1L, UserRole.STUDENT));
        when(leaveRepository.findByIdAndSchoolId(1L, 1L)).thenReturn(Optional.of(leave10));
        leaveService.deleteLeave(1L, 1L);
        verify(leaveRepository).delete(leave10);
    }

    @Test
    void deleteLeave_staffWithOnlyViewCannotDelete() {
        when(authContextService.resolveSchoolId(1L)).thenReturn(1L);
        when(authContextService.requireCurrentUser()).thenReturn(new AuthenticatedUser(50L, 1L, UserRole.TEACHER));
        when(leaveRepository.findByIdAndSchoolId(1L, 1L)).thenReturn(Optional.of(leave10));
        assertThrows(ForbiddenException.class, () -> leaveService.deleteLeave(1L, 1L));
        verify(leaveRepository, never()).delete(any());
    }

    @Test
    void deleteLeave_studentCannotCancelAnotherStudentRequest() {
        student10.setUserId(99L);
        when(authContextService.resolveSchoolId(1L)).thenReturn(1L);
        when(authContextService.requireCurrentUser()).thenReturn(new AuthenticatedUser(50L, 1L, UserRole.STUDENT));
        when(leaveRepository.findByIdAndSchoolId(1L, 1L)).thenReturn(Optional.of(leave10));
        assertThrows(ForbiddenException.class, () -> leaveService.deleteLeave(1L, 1L));
        verify(leaveRepository, never()).delete(any());
    }

    @Test
    void deleteLeave_staffWithEditCanDelete() {
        when(authContextService.resolveSchoolId(1L)).thenReturn(1L);
        when(authContextService.requireCurrentUser()).thenReturn(new AuthenticatedUser(50L, 1L, UserRole.ADMIN));
        when(leaveRepository.findByIdAndSchoolId(1L, 1L)).thenReturn(Optional.of(leave10));
        when(authorizationService.hasPermission(1L, 50L, "leave_management.student_leaves.edit")).thenReturn(true);
        leaveService.deleteLeave(1L, 1L);
        verify(leaveRepository).delete(leave10);
    }

}

