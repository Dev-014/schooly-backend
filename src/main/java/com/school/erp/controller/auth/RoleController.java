package com.school.erp.controller.auth;

import com.school.erp.api.ApiResponse;
import com.school.erp.dto.auth.*;
import com.school.erp.service.auth.RoleManagementService;
import jakarta.validation.Valid;
import com.school.erp.exception.ForbiddenException;
import com.school.erp.security.AuthContextHolder;
import com.school.erp.security.PermissionRequired;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping({"/api/roles", "/api/v1/roles"})
@RequiredArgsConstructor
public class RoleController {

    private static final String ROLE_SETTINGS = "settings.roles___permissions.view";
    private final RoleManagementService roleManagementService;

    @GetMapping
    public ResponseEntity<ApiResponse<List<RoleDto>>> getRoles(
            @RequestParam(required = false) Long schoolId) {
        requireSchool(schoolId);
        return ResponseEntity.ok(ApiResponse.success(roleManagementService.getRoles(schoolId), "Roles fetched successfully"));
    }

    @GetMapping("/{roleId}/permissions")
    @PermissionRequired(ROLE_SETTINGS)
    public ResponseEntity<ApiResponse<List<PermissionGroupDto>>> getRolePermissions(
            @RequestParam(required = false) Long schoolId,
            @PathVariable String roleId) {
        requireSchool(schoolId);
        return ResponseEntity.ok(ApiResponse.success(roleManagementService.getRolePermissions(schoolId, roleId), "Role permissions fetched successfully"));
    }

    @PutMapping("/{roleId}/permissions")
    @PermissionRequired(ROLE_SETTINGS)
    public ResponseEntity<ApiResponse<Void>> updateRolePermissions(
            @RequestParam(required = false) Long schoolId,
            @PathVariable String roleId,
            @RequestBody @Valid UpdateRolePermissionsRequest request) {
        requireSchool(schoolId);
        roleManagementService.updateRolePermissions(schoolId, roleId, request);
        return ResponseEntity.ok(ApiResponse.success(null, "Role permissions updated successfully"));
    }

    @PostMapping
    @PermissionRequired(ROLE_SETTINGS)
    public ResponseEntity<ApiResponse<RoleDto>> createRole(
            @RequestParam(required = false) Long schoolId,
            @RequestBody @Valid CreateRoleRequest request) {
        requireSchool(schoolId);
        return ResponseEntity.ok(ApiResponse.success(roleManagementService.createRole(schoolId, request), "Role created successfully"));
    }
    private void requireSchool(Long schoolId) {
        var user = AuthContextHolder.get();
        if (schoolId == null || user == null || !schoolId.equals(user.schoolId())) {
            throw new ForbiddenException("Role settings require the active school");
        }
    }
}
