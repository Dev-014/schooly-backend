package com.school.erp.controller.admin.frontoffice;

import com.school.erp.api.ApiResponse;
import com.school.erp.entity.frontoffice.FrontOfficeComplainType;
import com.school.erp.exception.BadRequestException;
import com.school.erp.exception.ResourceNotFoundException;
import com.school.erp.repository.frontoffice.FrontOfficeComplainTypeRepository;
import com.school.erp.security.AuthContextService;
import com.school.erp.security.PermissionRequired;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin/front-office/setup/complain-types")
@RequiredArgsConstructor
public class AdminFrontOfficeSetupController {

    private final FrontOfficeComplainTypeRepository repository;
    private final AuthContextService authContextService;

    @GetMapping
    @PermissionRequired({"front_office.setup_front_office.view", "front_office.complaints.view"})
    public ResponseEntity<ApiResponse<List<FrontOfficeComplainType>>> list(
            @RequestParam(required = false) Long schoolId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        return ResponseEntity.ok(ApiResponse.success(
                repository.findBySchoolIdOrderByIdDesc(effectiveSchoolId),
                "Complain types retrieved successfully"));
    }

    @PostMapping
    @PermissionRequired({"front_office.setup_front_office.view", "front_office.complaints.view"})
    public ResponseEntity<ApiResponse<FrontOfficeComplainType>> create(
            @RequestParam(required = false) Long schoolId,
            @RequestBody Map<String, Object> payload) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        String name = payload.get("name") != null ? payload.get("name").toString().trim() : "";
        if (name.isEmpty()) {
            throw new BadRequestException("Complain type name is required");
        }
        String description = payload.get("description") != null ? payload.get("description").toString().trim() : "";
        FrontOfficeComplainType saved = repository.save(FrontOfficeComplainType.builder()
                .schoolId(effectiveSchoolId)
                .name(name)
                .description(description)
                .build());
        return ResponseEntity.ok(ApiResponse.success(saved, "Complain type created successfully"));
    }

    @PutMapping("/{id}")
    @PermissionRequired({"front_office.setup_front_office.view", "front_office.complaints.view"})
    public ResponseEntity<ApiResponse<FrontOfficeComplainType>> update(
            @RequestParam(required = false) Long schoolId,
            @PathVariable Long id,
            @RequestBody Map<String, Object> payload) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        FrontOfficeComplainType entity = repository.findByIdAndSchoolId(id, effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Complain type not found: " + id));
        if (payload.get("name") != null && !payload.get("name").toString().trim().isEmpty()) {
            entity.setName(payload.get("name").toString().trim());
        }
        if (payload.containsKey("description")) {
            entity.setDescription(payload.get("description") != null ? payload.get("description").toString().trim() : "");
        }
        return ResponseEntity.ok(ApiResponse.success(repository.save(entity), "Complain type updated successfully"));
    }

    @DeleteMapping("/{id}")
    @PermissionRequired({"front_office.setup_front_office.view", "front_office.complaints.view"})
    public ResponseEntity<ApiResponse<Void>> delete(
            @RequestParam(required = false) Long schoolId,
            @PathVariable Long id) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        FrontOfficeComplainType entity = repository.findByIdAndSchoolId(id, effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Complain type not found: " + id));
        repository.delete(entity);
        return ResponseEntity.ok(ApiResponse.success(null, "Complain type deleted successfully"));
    }
}
