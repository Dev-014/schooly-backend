package com.school.erp.controller.admin;

import com.school.erp.dto.hr.BulkStaffAttendanceRequest;
import com.school.erp.dto.hr.MobileAttendanceRequest;
import com.school.erp.dto.hr.StaffAttendanceDTO;
import com.school.erp.dto.hr.StaffAttendanceRequest;
import com.school.erp.dto.hr.StaffAttendanceStatsDTO;
import com.school.erp.entity.hr.StaffAttendanceAuditLog;
import com.school.erp.security.PermissionRequired;
import com.school.erp.service.hr.StaffAttendanceService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping({"/api/v1/admin/schools/{schoolId}/hr/attendance", "/api/v1/admin/hr/attendance"})
@RequiredArgsConstructor
public class AdminHrAttendanceController {

    private final StaffAttendanceService attendanceService;

    @GetMapping("/register")
    @PermissionRequired("staff_hr.staff_attendance.view")
    public ResponseEntity<List<StaffAttendanceDTO>> getAttendanceRegister(
            @PathVariable(value = "schoolId", required = false) Long pathSchoolId,
            @RequestParam(value = "schoolId", required = false) Long paramSchoolId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) Long departmentId,
            @RequestParam(required = false) String search) {
        Long effectiveSchoolId = pathSchoolId != null ? pathSchoolId : paramSchoolId;
        return ResponseEntity.ok(attendanceService.getAttendanceRegister(effectiveSchoolId, date, departmentId, search));
    }

    @GetMapping("/stats")
    @PermissionRequired("staff_hr.staff_attendance.view")
    public ResponseEntity<StaffAttendanceStatsDTO> getAttendanceStats(
            @PathVariable(value = "schoolId", required = false) Long pathSchoolId,
            @RequestParam(value = "schoolId", required = false) Long paramSchoolId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        Long effectiveSchoolId = pathSchoolId != null ? pathSchoolId : paramSchoolId;
        return ResponseEntity.ok(attendanceService.getAttendanceStats(effectiveSchoolId, date));
    }

    @PostMapping("/bulk")
    @PermissionRequired("staff_hr.staff_attendance.view")
    public ResponseEntity<List<StaffAttendanceDTO>> bulkMarkAttendance(
            @PathVariable(value = "schoolId", required = false) Long pathSchoolId,
            @RequestParam(value = "schoolId", required = false) Long paramSchoolId,
            @Valid @RequestBody BulkStaffAttendanceRequest request) {
        Long effectiveSchoolId = pathSchoolId != null ? pathSchoolId : paramSchoolId;
        return ResponseEntity.ok(attendanceService.bulkMarkAttendance(effectiveSchoolId, request));
    }

    @PostMapping
    @PermissionRequired("staff_hr.staff_attendance.view")
    public ResponseEntity<StaffAttendanceDTO> markAttendance(
            @PathVariable(value = "schoolId", required = false) Long pathSchoolId,
            @RequestParam(value = "schoolId", required = false) Long paramSchoolId,
            @Valid @RequestBody StaffAttendanceRequest request) {
        Long effectiveSchoolId = pathSchoolId != null ? pathSchoolId : paramSchoolId;
        return ResponseEntity.ok(attendanceService.markAttendance(effectiveSchoolId, request));
    }

    @GetMapping
    @PermissionRequired("staff_hr.staff_attendance.view")
    public ResponseEntity<List<StaffAttendanceDTO>> getAttendanceByDate(
            @PathVariable(value = "schoolId", required = false) Long pathSchoolId,
            @RequestParam(value = "schoolId", required = false) Long paramSchoolId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        Long effectiveSchoolId = pathSchoolId != null ? pathSchoolId : paramSchoolId;
        return ResponseEntity.ok(attendanceService.getAttendanceByDate(effectiveSchoolId, date));
    }

    @GetMapping("/my")
    @PermissionRequired({"staff_hr.my_attendance.view", "staff_hr.staff_attendance.view"})
    public ResponseEntity<com.school.erp.dto.hr.StaffMonthlyAttendanceBreakdownDTO> getMyMonthlyAttendance(
            @PathVariable(value = "schoolId", required = false) Long pathSchoolId,
            @RequestParam(value = "schoolId", required = false) Long paramSchoolId,
            @RequestParam(required = false) Integer year,
            @RequestParam(required = false) Integer month) {
        Long effectiveSchoolId = pathSchoolId != null ? pathSchoolId : paramSchoolId;
        return ResponseEntity.ok(attendanceService.getMyMonthlyAttendance(effectiveSchoolId, year, month));
    }

    @GetMapping("/staff/{staffId}")
    @PermissionRequired("staff_hr.staff_attendance.view")
    public ResponseEntity<com.school.erp.dto.hr.StaffMonthlyAttendanceBreakdownDTO> getStaffMonthlyAttendance(
            @PathVariable(value = "schoolId", required = false) Long pathSchoolId,
            @RequestParam(value = "schoolId", required = false) Long paramSchoolId,
            @PathVariable Long staffId,
            @RequestParam(required = false) Integer year,
            @RequestParam(required = false) Integer month) {
        Long effectiveSchoolId = pathSchoolId != null ? pathSchoolId : paramSchoolId;
        return ResponseEntity.ok(attendanceService.getStaffMonthlyAttendance(effectiveSchoolId, staffId, year, month));
    }

    @GetMapping("/staff/{staffId}/yearly")
    @PermissionRequired("staff_hr.staff_attendance.view")
    public ResponseEntity<com.school.erp.dto.hr.StaffMonthlyAttendanceBreakdownDTO> getStaffYearlyAttendance(
            @PathVariable(value = "schoolId", required = false) Long pathSchoolId,
            @RequestParam(value = "schoolId", required = false) Long paramSchoolId,
            @PathVariable Long staffId,
            @RequestParam(required = false) Integer year) {
        Long effectiveSchoolId = pathSchoolId != null ? pathSchoolId : paramSchoolId;
        return ResponseEntity.ok(attendanceService.getStaffYearlyAttendance(effectiveSchoolId, staffId, year));
    }

    @GetMapping("/report")
    @PermissionRequired("staff_hr.staff_attendance.view")
    public ResponseEntity<com.school.erp.dto.hr.StaffAttendanceReportDTO> getAttendanceMonthlyReport(
            @PathVariable(value = "schoolId", required = false) Long pathSchoolId,
            @RequestParam(value = "schoolId", required = false) Long paramSchoolId,
            @RequestParam(required = false) Integer year,
            @RequestParam(required = false) Integer month,
            @RequestParam(required = false) Long departmentId) {
        Long effectiveSchoolId = pathSchoolId != null ? pathSchoolId : paramSchoolId;
        return ResponseEntity.ok(attendanceService.getAttendanceMonthlyReport(effectiveSchoolId, year, month, departmentId));
    }

    @PostMapping("/mobile-check-in")
    public ResponseEntity<StaffAttendanceDTO> mobileCheckIn(
            @PathVariable(value = "schoolId", required = false) Long pathSchoolId,
            @RequestParam(value = "schoolId", required = false) Long paramSchoolId,
            @RequestBody MobileAttendanceRequest request) {
        Long effectiveSchoolId = pathSchoolId != null ? pathSchoolId : paramSchoolId;
        return ResponseEntity.ok(attendanceService.markMobileAttendance(effectiveSchoolId, request));
    }

    @GetMapping("/location-config")
    @PermissionRequired("staff_hr.staff_attendance.view")
    public ResponseEntity<Map<String, Object>> getLocationConfig(
            @PathVariable(value = "schoolId", required = false) Long pathSchoolId,
            @RequestParam(value = "schoolId", required = false) Long paramSchoolId) {
        Long effectiveSchoolId = pathSchoolId != null ? pathSchoolId : paramSchoolId;
        return ResponseEntity.ok(attendanceService.getLocationConfig(effectiveSchoolId));
    }

    @PutMapping("/location-config")
    @PermissionRequired("staff_hr.staff_attendance.view")
    public ResponseEntity<Map<String, Object>> updateLocationConfig(
            @PathVariable(value = "schoolId", required = false) Long pathSchoolId,
            @RequestParam(value = "schoolId", required = false) Long paramSchoolId,
            @RequestBody Map<String, Object> body) {
        Long effectiveSchoolId = pathSchoolId != null ? pathSchoolId : paramSchoolId;
        Double lat = body.get("latitude") != null ? Double.valueOf(body.get("latitude").toString()) : null;
        Double lon = body.get("longitude") != null ? Double.valueOf(body.get("longitude").toString()) : null;
        Integer radius = body.get("radiusMeters") != null ? Integer.valueOf(body.get("radiusMeters").toString()) : 200;
        return ResponseEntity.ok(attendanceService.updateLocationConfig(effectiveSchoolId, lat, lon, radius));
    }

    @GetMapping("/audit-logs")
    @PermissionRequired("staff_hr.staff_attendance.view")
    public ResponseEntity<List<StaffAttendanceAuditLog>> getAuditLogs(
            @PathVariable(value = "schoolId", required = false) Long pathSchoolId,
            @RequestParam(value = "schoolId", required = false) Long paramSchoolId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        Long effectiveSchoolId = pathSchoolId != null ? pathSchoolId : paramSchoolId;
        return ResponseEntity.ok(attendanceService.getAuditLogs(effectiveSchoolId, date));
    }
}
