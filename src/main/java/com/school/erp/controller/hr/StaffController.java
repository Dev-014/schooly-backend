package com.school.erp.controller.hr;

import com.school.erp.api.ApiResponse;
import com.school.erp.api.PaginationMeta;
import com.school.erp.dto.staff.StaffRequest;
import com.school.erp.dto.staff.StaffResponse;
import com.school.erp.service.hr.StaffService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/staff")
public class StaffController {

    private final StaffService staffService;
    private final com.school.erp.service.hr.StaffAccountActivationService activationService;

    public StaffController(StaffService staffService, com.school.erp.service.hr.StaffAccountActivationService activationService) {
        this.staffService = staffService;
        this.activationService = activationService;
    }

    public record ActivationRequest(@jakarta.validation.constraints.NotBlank String roleId, boolean linkExistingAccount, String phone) {}

    @PostMapping("/{id}/activate-account")
    public ResponseEntity<ApiResponse<com.school.erp.service.hr.StaffAccountActivationService.Activation>> activateAccount(
            @PathVariable Long id, @RequestParam Long schoolId, @Valid @RequestBody ActivationRequest request) {
        return ResponseEntity.ok(ApiResponse.success(activationService.activate(schoolId, id, request.roleId(), request.linkExistingAccount(), request.phone()),
                "Staff account activated"));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<StaffResponse>>> getAllStaff(@RequestParam(required = false) Long schoolId,
            @RequestParam(required = false) String search, @RequestParam(required = false) String department,
            @RequestParam(required = false) String role, @RequestParam(required = false) String status,
            @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sortBy, @RequestParam(required = false) String sortDirection) {
        if (page != null || size != null || search != null || department != null || role != null || status != null) {
            java.util.Map<String, String> allowedSorts = java.util.Map.of("staffId", "staffCode", "name", "firstName", "department", "department", "designation", "designation", "mobile", "phone", "biometricId", "biometricId");
            String sortField = allowedSorts.getOrDefault(sortBy == null ? "" : sortBy, "firstName");
            var direction = "desc".equalsIgnoreCase(sortDirection) ? org.springframework.data.domain.Sort.Direction.DESC : org.springframework.data.domain.Sort.Direction.ASC;
            var pageable = org.springframework.data.domain.PageRequest.of(Math.max(0, page == null ? 0 : page), Math.min(100, Math.max(1, size == null ? 20 : size)), org.springframework.data.domain.Sort.by(direction, sortField).and(org.springframework.data.domain.Sort.by("id")));
            var result = staffService.searchStaff(schoolId, search, department, role, status, pageable);
            return ResponseEntity.ok(ApiResponse.success(result.getContent(), "Staff fetched successfully", new PaginationMeta(result.getNumber(), result.getSize(), result.getTotalElements())));
        }
        return ResponseEntity.ok(ApiResponse.success(
                staffService.getAllStaff(schoolId),
                "Staff fetched successfully"
        ));
    }

    @GetMapping("/stats")
    public ResponseEntity<ApiResponse<com.school.erp.dto.staff.StaffStatsResponse>> getStaffStats(@RequestParam(required = false) Long schoolId) {
        return ResponseEntity.ok(ApiResponse.success(
                staffService.getStaffStats(schoolId),
                "Staff stats fetched successfully"
        ));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<StaffResponse>> getStaffById(
            @PathVariable Long id,
            @RequestParam(required = false) Long schoolId
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                staffService.getStaffById(id, schoolId),
                "Staff fetched successfully"
        ));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<StaffResponse>> createStaff(@Valid @RequestBody StaffRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                staffService.createStaff(request),
                "Staff created successfully"
        ));
    }

    @PutMapping("/{id}")
    public ResponseEntity<ApiResponse<StaffResponse>> updateStaff(
            @PathVariable Long id,
            @RequestParam(required = false) Long schoolId,
            @Valid @RequestBody StaffRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                staffService.updateStaff(id, schoolId, request),
                "Staff updated successfully"
        ));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse<Void>> deleteStaff(
            @PathVariable Long id,
            @RequestParam(required = false) Long schoolId
    ) {
        staffService.deleteStaff(id, schoolId);
        return ResponseEntity.ok(ApiResponse.success(null, "Staff deleted successfully"));
    }
}
