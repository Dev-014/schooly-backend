package com.school.erp.service.attendance;

import com.school.erp.entity.auth.UserRole;
import com.school.erp.entity.student.Student;
import com.school.erp.entity.student.StudentParent;
import com.school.erp.entity.superadmin.School;
import com.school.erp.exception.ForbiddenException;
import com.school.erp.exception.UnauthorizedException;
import com.school.erp.repository.academic.*;
import com.school.erp.repository.attendance.AttendanceRepository;
import com.school.erp.repository.attendance.SubjectAttendanceRepository;
import com.school.erp.repository.auth.UserAssignmentRepository;
import com.school.erp.repository.hr.StaffRepository;
import com.school.erp.repository.student.StudentLeaveRepository;
import com.school.erp.repository.student.StudentParentRepository;
import com.school.erp.repository.student.StudentRepository;
import com.school.erp.repository.superadmin.SchoolRepository;
import com.school.erp.security.AuthContextService;
import com.school.erp.security.AuthenticatedUser;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AttendancePersonalAccessTest {
    private Student student(long id, long schoolId) {
        var school = new School();
        school.setId(schoolId);
        var student = new Student();
        student.setId(id);
        student.setSchool(school);
        return student;
    }

    @Test
    void dailyAttendanceRejectsAnotherStudentsId() {
        var students = mock(StudentRepository.class);
        var records = mock(AttendanceRepository.class);
        var context = mock(AuthContextService.class);
        when(context.resolveSchoolId(4L)).thenReturn(4L);
        when(context.getCurrentUserOrNull()).thenReturn(new AuthenticatedUser(20L, 4L, UserRole.STUDENT));
        when(students.existsById(99L)).thenReturn(true);
        when(students.findByUserId(20L)).thenReturn(List.of(student(10L, 4L)));
        var service = new AttendanceService(records, mock(SchoolRepository.class), students,
                mock(SchoolClassRepository.class), mock(StudentLeaveRepository.class), mock(StaffRepository.class),
                mock(ClassTeacherAssignmentRepository.class), mock(UserAssignmentRepository.class), context);

        assertThrows(UnauthorizedException.class, () -> service.getAttendance(4L, 99L, null, null,
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31)));
        verify(records, never()).findBySchoolIdAndStudentIdAndAttendanceDateBetween(any(), any(), any(), any());
    }

    @Test
    void subjectAttendanceRejectsAnUnlinkedChild() {
        var students = mock(StudentRepository.class);
        var records = mock(SubjectAttendanceRepository.class);
        var context = mock(AuthContextService.class);
        var parents = mock(StudentParentRepository.class);
        var relation = mock(StudentParent.class);
        when(context.resolveSchoolId(4L)).thenReturn(4L);
        when(context.getCurrentUserOrNull()).thenReturn(new AuthenticatedUser(20L, 4L, UserRole.PARENT));
        when(relation.getStudent()).thenReturn(student(10L, 4L));
        when(parents.findByIdParentUserId(20L)).thenReturn(List.of(relation));
        var service = new SubjectAttendanceService(records, mock(SchoolRepository.class), students,
                mock(SchoolClassRepository.class), mock(SectionRepository.class), mock(SubjectRepository.class),
                mock(TimetableEntryRepository.class), mock(ClassTeacherAssignmentRepository.class),
                mock(UserAssignmentRepository.class), mock(StaffRepository.class), context);
        ReflectionTestUtils.setField(service, "studentParentRepository", parents);

        assertThrows(ForbiddenException.class, () -> service.getSubjectAttendanceByRange(4L, null, null, null,
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31), 99L));
        verify(records, never()).findBySchoolIdAndStudentIdAndAttendanceDateBetween(any(), any(), any(), any());
    }
}
