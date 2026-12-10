package com.school.erp.controller.certificate;

import com.school.erp.api.ApiResponse;
import com.school.erp.dto.certificate.IdCardConfigurationDTO;
import com.school.erp.entity.certificate.IdCardConfiguration;
import com.school.erp.repository.certificate.IdCardConfigurationRepository;
import com.school.erp.security.PermissionRequired;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;

@RestController
@RequestMapping({"/api/v1/certificates/id-card-config", "/api/id-card-config"})
@RequiredArgsConstructor
public class IdCardConfigurationController {

    private final IdCardConfigurationRepository configRepository;

    @GetMapping
    @PermissionRequired("certificates.certificate.view")
    public ResponseEntity<ApiResponse<IdCardConfigurationDTO>> getConfig(
            @RequestParam(defaultValue = "1") Long schoolId
    ) {
        IdCardConfigurationDTO dto = configRepository.findBySchoolId(schoolId)
                .map(entity -> IdCardConfigurationDTO.builder()
                        .schoolId(entity.getSchoolId())
                        .studentConfigJson(entity.getStudentConfigJson())
                        .staffConfigJson(entity.getStaffConfigJson())
                        .build())
                .orElseGet(() -> IdCardConfigurationDTO.builder()
                        .schoolId(schoolId)
                        .studentConfigJson("")
                        .staffConfigJson("")
                        .build());
        return ResponseEntity.ok(ApiResponse.success(dto, "ID card configuration fetched successfully"));
    }

    @RequestMapping(method = {RequestMethod.PUT, RequestMethod.POST})
    @PermissionRequired("certificates.certificate.edit")
    public ResponseEntity<ApiResponse<IdCardConfigurationDTO>> saveConfig(
            @RequestParam(defaultValue = "1") Long schoolId,
            @RequestBody IdCardConfigurationDTO request
    ) {
        Long resolvedSchoolId = request.getSchoolId() != null ? request.getSchoolId() : schoolId;
        IdCardConfiguration entity = configRepository.findBySchoolId(resolvedSchoolId)
                .orElseGet(() -> IdCardConfiguration.builder()
                        .schoolId(resolvedSchoolId)
                        .studentConfigJson("{}")
                        .staffConfigJson("{}")
                        .build());

        if (request.getStudentConfigJson() != null) {
            entity.setStudentConfigJson(request.getStudentConfigJson());
        }
        if (request.getStaffConfigJson() != null) {
            entity.setStaffConfigJson(request.getStaffConfigJson());
        }
        entity.setUpdatedAt(LocalDateTime.now());
        IdCardConfiguration saved = configRepository.save(entity);

        IdCardConfigurationDTO response = IdCardConfigurationDTO.builder()
                .schoolId(saved.getSchoolId())
                .studentConfigJson(saved.getStudentConfigJson())
                .staffConfigJson(saved.getStaffConfigJson())
                .build();
        return ResponseEntity.ok(ApiResponse.success(response, "ID card configuration saved successfully"));
    }
}
