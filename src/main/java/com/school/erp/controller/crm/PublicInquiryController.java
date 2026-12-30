package com.school.erp.controller.crm;

import com.school.erp.api.ApiResponse;
import com.school.erp.dto.crm.CrmLeadDto;
import com.school.erp.dto.crm.PublicInquiryRequest;
import com.school.erp.service.superadmin.SalesCrmService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping({"/api/v1/public/inquiries", "/api/public/inquiries"})
@RequiredArgsConstructor
public class PublicInquiryController {

    private final SalesCrmService crmService;

    @PostMapping
    @Operation(
            summary = "Submit Website Contact Inquiry",
            description = "Saves a public inquiry from dm-tech.in/contact into Super Admin CRM Leads and notifies help@dm-tech.in."
    )
    public ResponseEntity<ApiResponse<Map<String, Object>>> submitInquiry(
            @Valid @RequestBody PublicInquiryRequest request
    ) {
        CrmLeadDto lead = crmService.createPublicInquiry(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                Map.of("id", lead.getId()),
                "Inquiry submitted successfully."
        ));
    }
}
