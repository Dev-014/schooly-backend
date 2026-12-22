package com.school.erp.controller.admin;

import com.school.erp.dto.hr.SchoolHolidayDTO;
import com.school.erp.dto.hr.SchoolHolidayRequest;
import com.school.erp.security.PermissionRequired;
import com.school.erp.service.hr.SchoolHolidayService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping({"/api/v1/admin/schools/{schoolId}/hr/holidays", "/api/v1/admin/hr/holidays"})
@RequiredArgsConstructor
public class AdminHrHolidayController {

    private final SchoolHolidayService holidayService;

    private Long resolveSchoolId(Long pathSchoolId, Long paramSchoolId) {
        Long schoolId = pathSchoolId != null ? pathSchoolId : paramSchoolId;
        if (schoolId == null) {
            throw new IllegalArgumentException("schoolId must be provided either in the path or as a query parameter");
        }
        return schoolId;
    }

    @GetMapping
    @PermissionRequired({
            "staff_hr.my_attendance.view",
            "staff_hr.apply_leave.view",
            "staff_hr.staff_attendance.view",
            "staff_hr.payroll.view",
            "staff_hr.staff.view",
            "leave_management.staff_leaves.view"
    })
    public ResponseEntity<List<SchoolHolidayDTO>> getHolidays(
            @PathVariable(value = "schoolId", required = false) Long pathSchoolId,
            @RequestParam(value = "schoolId", required = false) Long paramSchoolId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        return ResponseEntity.ok(holidayService.getHolidays(resolveSchoolId(pathSchoolId, paramSchoolId), startDate, endDate));
    }

    @PostMapping
    @PermissionRequired({"staff_hr.staff.edit", "leave_management.staff_leaves.edit"})
    public ResponseEntity<SchoolHolidayDTO> createHoliday(
            @PathVariable(value = "schoolId", required = false) Long pathSchoolId,
            @RequestParam(value = "schoolId", required = false) Long paramSchoolId,
            @Valid @RequestBody SchoolHolidayRequest request) {
        return ResponseEntity.ok(holidayService.createHoliday(resolveSchoolId(pathSchoolId, paramSchoolId), request));
    }

    @PutMapping("/{id}")
    @PermissionRequired({"staff_hr.staff.edit", "leave_management.staff_leaves.edit"})
    public ResponseEntity<SchoolHolidayDTO> updateHoliday(
            @PathVariable(value = "schoolId", required = false) Long pathSchoolId,
            @RequestParam(value = "schoolId", required = false) Long paramSchoolId,
            @PathVariable Long id,
            @Valid @RequestBody SchoolHolidayRequest request) {
        return ResponseEntity.ok(holidayService.updateHoliday(resolveSchoolId(pathSchoolId, paramSchoolId), id, request));
    }

    @DeleteMapping("/{id}")
    @PermissionRequired({"staff_hr.staff.edit", "leave_management.staff_leaves.edit"})
    public ResponseEntity<Void> deleteHoliday(
            @PathVariable(value = "schoolId", required = false) Long pathSchoolId,
            @RequestParam(value = "schoolId", required = false) Long paramSchoolId,
            @PathVariable Long id) {
        holidayService.deleteHoliday(resolveSchoolId(pathSchoolId, paramSchoolId), id);
        return ResponseEntity.noContent().build();
    }
}
