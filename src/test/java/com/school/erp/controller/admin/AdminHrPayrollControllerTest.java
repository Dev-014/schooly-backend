package com.school.erp.controller.admin;

import com.school.erp.dto.hr.StaffPayrollDTO;
import com.school.erp.dto.hr.StaffPayslipDTO;
import com.school.erp.entity.auth.UserRole;
import com.school.erp.security.AuthContextHolder;
import com.school.erp.security.AuthFilterConfig;
import com.school.erp.security.AuthenticatedUser;
import com.school.erp.security.JwtAuthenticationFilter;
import com.school.erp.service.auth.AuthorizationService;
import com.school.erp.service.hr.StaffPayrollService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(
        controllers = AdminHrPayrollController.class,
        excludeFilters = {
                @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = JwtAuthenticationFilter.class),
                @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = AuthFilterConfig.class)
        }
)
class AdminHrPayrollControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private StaffPayrollService payrollService;

    @MockitoBean
    private AuthorizationService authorizationService;

    @AfterEach
    void tearDown() {
        AuthContextHolder.clear();
    }

    @Test
    void testGetMyPayrolls_PermittedWithMyPayslipsPermission() throws Exception {
        AuthContextHolder.set(new AuthenticatedUser(5L, 1000L, UserRole.TEACHER));
        when(authorizationService.hasPermission(eq(1000L), eq(5L), eq("staff_hr.my_payslips.view"))).thenReturn(true);

        StaffPayrollDTO dto = new StaffPayrollDTO();
        dto.setId(10L);
        dto.setNetPayableSalary(BigDecimal.valueOf(50000));
        when(payrollService.getMyPayrolls(1000L)).thenReturn(List.of(dto));

        mockMvc.perform(get("/api/v1/admin/schools/1000/hr/payroll/my")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(10));
    }

    @Test
    void testGetMyPayslip_PermittedForCustomStaffRole() throws Exception {
        AuthContextHolder.set(new AuthenticatedUser(8L, 1000L, UserRole.STAFF));
        when(authorizationService.hasPermission(eq(1000L), eq(8L), eq("staff_hr.my_payslips.view"))).thenReturn(true);

        StaffPayslipDTO payslip = StaffPayslipDTO.builder()
                .payrollId(10L)
                .staffName("Jane Staff")
                .netPayableSalary(BigDecimal.valueOf(45000))
                .build();
        when(payrollService.getMyPayslip(1000L, 10L)).thenReturn(payslip);

        mockMvc.perform(get("/api/v1/admin/schools/1000/hr/payroll/my/10/payslip")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.staffName").value("Jane Staff"));
    }

    @Test
    void testGetMyPayrolls_ForbiddenWithoutPermission() throws Exception {
        AuthContextHolder.set(new AuthenticatedUser(9L, 1000L, UserRole.STAFF));
        when(authorizationService.hasPermission(eq(1000L), eq(9L), anyString())).thenReturn(false);

        mockMvc.perform(get("/api/v1/admin/schools/1000/hr/payroll/my")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden());
    }
}
