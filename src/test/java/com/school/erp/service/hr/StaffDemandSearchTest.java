package com.school.erp.service.hr;

import com.school.erp.controller.hr.StaffController;
import com.school.erp.entity.hr.Staff;
import com.school.erp.entity.hr.SchoolDepartment;
import com.school.erp.entity.hr.SchoolDesignation;
import com.school.erp.repository.hr.SchoolDepartmentRepository;
import com.school.erp.repository.hr.SchoolDesignationRepository;
import com.school.erp.entity.superadmin.School;
import com.school.erp.repository.academic.ClassTeacherAssignmentRepository;
import com.school.erp.repository.auth.RoleRepository;
import com.school.erp.repository.auth.UserRepository;
import com.school.erp.repository.auth.UserRoleMappingRepository;
import com.school.erp.repository.auth.UserSchoolRoleRepository;
import com.school.erp.repository.hr.StaffRepository;
import com.school.erp.repository.superadmin.SchoolRepository;
import com.school.erp.security.AuthContextService;
import com.school.erp.service.auth.RoleSyncService;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class StaffDemandSearchTest {
    @Test
    void filteredSearchUsesResolvedSchoolAndPagedRepositoryResults() {
        var repository = mock(StaffRepository.class);
        var auth = mock(AuthContextService.class);
        var assignments = mock(ClassTeacherAssignmentRepository.class);
        when(auth.resolveSchoolId(4L)).thenReturn(4L);
        var school = new School(); school.setId(4L);
        var staff = new Staff(); staff.setId(5L); staff.setSchool(school); staff.setFirstName("Asha"); staff.setLastName("Rao"); staff.setDepartmentId(7L); staff.setDesignationId(9L);
        Pageable requested = PageRequest.of(1, 10);
        when(repository.findAll(any(Specification.class), eq(requested))).thenReturn(new PageImpl<>(List.of(staff), requested, 21));
        when(assignments.findBySchoolIdAndStaffIdInAndStatus(eq(4L), anyCollection(), eq("ACTIVE"))).thenReturn(List.of());
        var service = new StaffService(repository, mock(SchoolRepository.class), mock(UserRepository.class), auth, assignments, mock(UserSchoolRoleRepository.class), mock(RoleSyncService.class), mock(RoleRepository.class), mock(UserRoleMappingRepository.class));
        var departments = mock(SchoolDepartmentRepository.class);
        var designations = mock(SchoolDesignationRepository.class);
        var department = new SchoolDepartment(); department.setId(7L); department.setName("Science");
        var designation = new SchoolDesignation(); designation.setId(9L); designation.setName("Teacher");
        when(departments.findBySchoolIdAndIdIn(eq(4L), anyCollection())).thenReturn(List.of(department));
        when(designations.findBySchoolIdAndIdIn(eq(4L), anyCollection())).thenReturn(List.of(designation));
        org.springframework.test.util.ReflectionTestUtils.setField(service, "departmentRepository", departments);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "designationRepository", designations);

        var result = service.searchStaff(4L, "Asha", "Science", "Teacher", "ACTIVE", requested);
        assertEquals(21, result.getTotalElements());
        assertEquals(5L, result.getContent().get(0).id());
        assertEquals("Science", result.getContent().get(0).department());
        assertEquals("Teacher", result.getContent().get(0).designation());
        verify(repository).findAll(any(Specification.class), eq(requested));
        verify(repository, never()).findBySchoolId(anyLong());
        verify(assignments).findBySchoolIdAndStaffIdInAndStatus(eq(4L), argThat(ids -> ids.size() == 1 && ids.contains(5L)), eq("ACTIVE"));
        verify(departments).findBySchoolIdAndIdIn(eq(4L), argThat(ids -> ids.size() == 1 && ids.contains(7L)));
        verify(designations).findBySchoolIdAndIdIn(eq(4L), argThat(ids -> ids.size() == 1 && ids.contains(9L)));
    }

    @Test
    void controllerUsesFilteredEndpointAndClampsPaging() {
        var service = mock(StaffService.class);
        var controller = new StaffController(service, mock(StaffAccountActivationService.class));
        when(service.searchStaff(eq(4L), eq("Asha"), isNull(), isNull(), isNull(), any(Pageable.class)))
                .thenAnswer(call -> new PageImpl<>(List.of(), call.getArgument(5), 0));
        var response = controller.getAllStaff(4L, "Asha", null, null, null, -1, 1000, "name", "desc");
        assertEquals(0, response.getBody().pagination().page());
        assertEquals(100, response.getBody().pagination().size());
        verify(service).searchStaff(eq(4L), eq("Asha"), isNull(), isNull(), isNull(), argThat(p -> p.getPageNumber() == 0 && p.getPageSize() == 100 && p.getSort().getOrderFor("firstName").isDescending()));
        verify(service, never()).getAllStaff(anyLong());
    }
}
