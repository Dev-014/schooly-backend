package com.school.erp.service.hr;

import com.school.erp.dto.hr.StaffLeaveDTO;
import com.school.erp.entity.auth.Role;
import com.school.erp.entity.auth.User;
import com.school.erp.entity.auth.UserRole;
import com.school.erp.entity.auth.UserRoleMapping;
import com.school.erp.entity.hr.LeaveApprovalConfig;
import com.school.erp.entity.hr.SchoolLeaveType;
import com.school.erp.entity.hr.Staff;
import com.school.erp.entity.hr.StaffLeave;
import com.school.erp.entity.hr.StaffLeaveApprovalLog;
import com.school.erp.entity.hr.StaffLeaveBalance;
import com.school.erp.entity.superadmin.School;
import com.school.erp.exception.ForbiddenException;
import com.school.erp.repository.auth.UserRepository;
import com.school.erp.repository.auth.UserRoleMappingRepository;
import com.school.erp.repository.hr.LeaveApprovalConfigRepository;
import com.school.erp.repository.hr.SchoolLeaveTypeRepository;
import com.school.erp.repository.hr.StaffLeaveApprovalLogRepository;
import com.school.erp.repository.hr.StaffLeaveBalanceRepository;
import com.school.erp.repository.hr.StaffLeaveRepository;
import com.school.erp.repository.hr.StaffRepository;
import com.school.erp.repository.superadmin.SchoolRepository;
import com.school.erp.security.AuthenticatedUser;
import com.school.erp.security.AuthContextHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class StaffLeaveHierarchyTest {

    @Mock private StaffLeaveRepository staffLeaveRepository;
    @Mock private StaffRepository staffRepository;
    @Mock private SchoolLeaveTypeRepository leaveTypeRepository;
    @Mock private StaffLeaveBalanceRepository leaveBalanceRepository;
    @Mock private SchoolRepository schoolRepository;
    @Mock private LeaveApprovalConfigRepository approvalConfigRepository;
    @Mock private StaffLeaveApprovalLogRepository approvalLogRepository;
    @Mock private UserRepository userRepository;
    @Mock private UserRoleMappingRepository userRoleMappingRepository;
    @Mock private StaffPayrollService staffPayrollService;

    @InjectMocks
    private StaffLeaveService staffLeaveService;

    private School school;
    private Staff applicant;
    private Staff manager;
    private SchoolLeaveType paidLeaveType;
    private StaffLeave pendingLeave;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(staffLeaveService, "approvalConfigRepository", approvalConfigRepository);
        ReflectionTestUtils.setField(staffLeaveService, "approvalLogRepository", approvalLogRepository);
        ReflectionTestUtils.setField(staffLeaveService, "userRepository", userRepository);
        ReflectionTestUtils.setField(staffLeaveService, "userRoleMappingRepository", userRoleMappingRepository);
        ReflectionTestUtils.setField(staffLeaveService, "staffPayrollService", staffPayrollService);

        school = new School();
        school.setId(1000L);

        manager = new Staff();
        manager.setId(20L);
        manager.setSchool(school);
        manager.setUserId(200L);
        manager.setStatus("ACTIVE");

        applicant = new Staff();
        applicant.setId(10L);
        applicant.setSchool(school);
        applicant.setUserId(100L);
        applicant.setFirstName("Aarav");
        applicant.setLastName("Patel");
        applicant.setDepartmentId(5L);
        applicant.setReportingManagerId(20L);
        applicant.setStatus("ACTIVE");

        paidLeaveType = new SchoolLeaveType();
        paidLeaveType.setId(1L);
        paidLeaveType.setSchool(school);
        paidLeaveType.setName("Casual Leave");
        paidLeaveType.setDaysAllowed(10);
        paidLeaveType.setIsPaid(true);

        pendingLeave = new StaffLeave();
        pendingLeave.setId(500L);
        pendingLeave.setSchool(school);
        pendingLeave.setStaff(applicant);
        pendingLeave.setLeaveTypeId(1L);
        pendingLeave.setStartDate(LocalDate.of(2026, 12, 10));
        pendingLeave.setEndDate(LocalDate.of(2026, 12, 12));
        pendingLeave.setNumberOfDays(new BigDecimal("3"));
        pendingLeave.setStatus("PENDING");
        pendingLeave.setCurrentApprovalLevel(1);
    }

    @AfterEach
    void tearDown() {
        AuthContextHolder.clear();
    }

    private LeaveApprovalConfig config(int level, String type, String roleId, Long staffId, Long deptId) {
        LeaveApprovalConfig c = new LeaveApprovalConfig();
        c.setId((long) level * 10);
        c.setSchoolId(1000L);
        c.setApprovalLevel(level);
        c.setApproverType(type);
        c.setRoleId(roleId);
        c.setStaffId(staffId);
        c.setDepartmentId(deptId);
        c.setIsActive(true);
        return c;
    }

    @Test
    void multiLevelHierarchy_reportingManagerApprovesLevel1_staysPendingWithoutBalanceDeduction() {
        AuthContextHolder.set(new AuthenticatedUser(200L, 1000L, UserRole.TEACHER, null));
        when(staffLeaveRepository.findById(500L)).thenReturn(Optional.of(pendingLeave));
        when(staffRepository.findBySchoolIdAndUserId(1000L, 200L)).thenReturn(Optional.of(manager));
        when(staffRepository.findByIdAndSchoolId(20L, 1000L)).thenReturn(Optional.of(manager));
        when(approvalConfigRepository.findBySchoolIdAndIsActiveTrueOrderByApprovalLevelAscIdAsc(1000L))
                .thenReturn(List.of(
                        config(1, "REPORTING_MANAGER", null, null, null),
                        config(2, "ROLE", "ROLE_PRINCIPAL", null, null)
                ));
        when(approvalLogRepository.findByStaffLeaveIdOrderByActedAtAsc(500L)).thenReturn(List.of());
        when(userRoleMappingRepository.findBySchoolIdAndUserIdAndIsActiveTrue(1000L, 200L)).thenReturn(List.of());
        when(leaveTypeRepository.findById(1L)).thenReturn(Optional.of(paidLeaveType));
        when(staffLeaveRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(userRepository.findById(200L)).thenReturn(Optional.of(new User()));

        StaffLeaveDTO result = staffLeaveService.approveLeave(1000L, 500L, null, "APPROVED", "L1 ok");

        assertEquals("PENDING", result.getStatus());
        assertEquals(2, result.getCurrentApprovalLevel());
        assertTrue(result.getReply().contains("Level 1 approved; awaiting Level 2 approval"));
        verify(leaveBalanceRepository, never()).save(any());
        verify(staffPayrollService, never()).recalculateDraftPayrollsForLeave(any(), any(), any(), any());
    }

    @Test
    void finalLevelApproval_deductsBalance_convertsExcessToUnpaid_andRecalculatesPayroll() {
        AuthContextHolder.set(new AuthenticatedUser(300L, 1000L, UserRole.TEACHER, null));
        Role principalRole = new Role();
        principalRole.setId("ROLE_PRINCIPAL");
        UserRoleMapping mapping = new UserRoleMapping();
        mapping.setRole(principalRole);

        StaffLeaveApprovalLog l1Log = new StaffLeaveApprovalLog();
        l1Log.setApprovalLevel(1);
        l1Log.setAction("APPROVED");

        StaffLeaveBalance balance = new StaffLeaveBalance();
        balance.setTotalLeaves(new BigDecimal("10"));
        balance.setUsedLeaves(new BigDecimal("9")); // Only 1 day remaining, requesting 3 days -> 2 unpaid!
        balance.setRemainingLeaves(new BigDecimal("1"));

        when(staffLeaveRepository.findById(500L)).thenReturn(Optional.of(pendingLeave));
        when(staffRepository.findBySchoolIdAndUserId(1000L, 300L)).thenReturn(Optional.empty());
        when(staffRepository.findByUserId(300L)).thenReturn(Optional.empty());
        when(approvalConfigRepository.findBySchoolIdAndIsActiveTrueOrderByApprovalLevelAscIdAsc(1000L))
                .thenReturn(List.of(
                        config(1, "REPORTING_MANAGER", null, null, null),
                        config(2, "ROLE", "ROLE_PRINCIPAL", null, null)
                ));
        when(approvalLogRepository.findByStaffLeaveIdOrderByActedAtAsc(500L)).thenReturn(List.of(l1Log));
        when(userRoleMappingRepository.findBySchoolIdAndUserIdAndIsActiveTrue(1000L, 300L)).thenReturn(List.of(mapping));
        when(leaveTypeRepository.findById(1L)).thenReturn(Optional.of(paidLeaveType));
        when(leaveBalanceRepository.findByStaffIdAndLeaveTypeId(10L, 1L)).thenReturn(Optional.of(balance));
        when(staffLeaveRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(userRepository.findById(300L)).thenReturn(Optional.of(new User()));

        StaffLeaveDTO result = staffLeaveService.approveLeave(1000L, 500L, null, "APPROVED", "Final ok");

        assertEquals("APPROVED", result.getStatus());
        assertTrue(result.getIsUnpaid());
        assertEquals(new BigDecimal("2"), result.getUnpaidDays());
        assertEquals(new BigDecimal("10"), balance.getUsedLeaves());
        assertEquals(BigDecimal.ZERO, balance.getRemainingLeaves());
        verify(staffPayrollService).recalculateDraftPayrollsForLeave(
                1000L, 10L, LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 12));
    }

    @Test
    void missingReportingManager_allowsAdminFallbackAndRecordsOverrideLog() {
        applicant.setReportingManagerId(null);
        AuthContextHolder.set(new AuthenticatedUser(1L, 1000L, UserRole.ADMIN, null));

        when(staffLeaveRepository.findById(500L)).thenReturn(Optional.of(pendingLeave));
        when(staffRepository.findBySchoolIdAndUserId(1000L, 1L)).thenReturn(Optional.empty());
        when(staffRepository.findByUserId(1L)).thenReturn(Optional.empty());
        when(approvalConfigRepository.findBySchoolIdAndIsActiveTrueOrderByApprovalLevelAscIdAsc(1000L))
                .thenReturn(List.of(config(1, "REPORTING_MANAGER", null, null, null)));
        when(approvalLogRepository.findByStaffLeaveIdOrderByActedAtAsc(500L)).thenReturn(List.of());
        when(leaveTypeRepository.findById(1L)).thenReturn(Optional.of(paidLeaveType));
        when(leaveBalanceRepository.findByStaffIdAndLeaveTypeId(10L, 1L)).thenReturn(Optional.empty());
        when(staffLeaveRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(userRepository.findById(1L)).thenReturn(Optional.of(new User()));

        StaffLeaveDTO result = staffLeaveService.approveLeave(1000L, 500L, null, "APPROVED", "Fallback approved");

        assertEquals("APPROVED", result.getStatus());
        ArgumentCaptor<StaffLeaveApprovalLog> logCaptor = ArgumentCaptor.forClass(StaffLeaveApprovalLog.class);
        verify(approvalLogRepository).save(logCaptor.capture());
        assertTrue(logCaptor.getValue().getComments().contains("[Admin Override]"));
    }

    @Test
    void unauthorizedStaff_cannotApproveAnotherStaffLeave() {
        AuthContextHolder.set(new AuthenticatedUser(999L, 1000L, UserRole.TEACHER, null));
        Staff randomTeacher = new Staff();
        randomTeacher.setId(99L);
        randomTeacher.setSchool(school);

        when(staffLeaveRepository.findById(500L)).thenReturn(Optional.of(pendingLeave));
        when(staffRepository.findBySchoolIdAndUserId(1000L, 999L)).thenReturn(Optional.of(randomTeacher));
        when(approvalConfigRepository.findBySchoolIdAndIsActiveTrueOrderByApprovalLevelAscIdAsc(1000L))
                .thenReturn(List.of(config(1, "REPORTING_MANAGER", null, null, null)));
        when(approvalLogRepository.findByStaffLeaveIdOrderByActedAtAsc(500L)).thenReturn(List.of());
        when(userRoleMappingRepository.findBySchoolIdAndUserIdAndIsActiveTrue(1000L, 999L)).thenReturn(List.of());
        when(staffRepository.findByIdAndSchoolId(20L, 1000L)).thenReturn(Optional.of(manager));

        assertThrows(ForbiddenException.class,
                () -> staffLeaveService.approveLeave(1000L, 500L, null, "APPROVED", "No"));
    }

    @Test
    void emptyHierarchy_unauthorizedTeacherWithoutEditPermissionThrowsForbidden() {
        AuthContextHolder.set(new AuthenticatedUser(999L, 1000L, UserRole.TEACHER, null));
        when(staffLeaveRepository.findById(500L)).thenReturn(Optional.of(pendingLeave));
        when(staffRepository.findBySchoolIdAndUserId(1000L, 999L)).thenReturn(Optional.empty());
        when(staffRepository.findByUserId(999L)).thenReturn(Optional.empty());
        when(approvalConfigRepository.findBySchoolIdAndIsActiveTrueOrderByApprovalLevelAscIdAsc(1000L))
                .thenReturn(List.of());

        assertThrows(ForbiddenException.class,
                () -> staffLeaveService.approveLeave(1000L, 500L, null, "APPROVED", null));
    }
}
