package com.school.erp.controller.finance;

import com.school.erp.api.ApiResponse;
import com.school.erp.exception.ForbiddenException;
import com.school.erp.security.AuthContextHolder;
import com.school.erp.security.AuthenticatedUser;
import com.school.erp.security.PermissionRequired;
import com.school.erp.service.finance.SchoolGatewayService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/settings/payment")
public class PaymentSettingsController {
    private final SchoolGatewayService gateway;

    public PaymentSettingsController(SchoolGatewayService gateway) {
        this.gateway = gateway;
    }

    public record SaveRequest(@NotBlank @Size(max = 100) String keyId,
                              @NotBlank @Size(max = 256) String keySecret,
                              @NotBlank @Size(min = 24, max = 256) String webhookSecret) {
        @Override
        public String toString() {
            return "Razorpay settings request";
        }
    }

    @GetMapping
    @PermissionRequired({SchoolGatewayService.VIEW, SchoolGatewayService.MANAGE})
    public ApiResponse<SchoolGatewayService.Details> get() {
        return ApiResponse.success(gateway.details(actor().schoolId()), "Payment settings loaded");
    }

    @PutMapping
    @PermissionRequired(SchoolGatewayService.MANAGE)
    public ApiResponse<SchoolGatewayService.Details> save(@Valid @RequestBody SaveRequest request) {
        var actor = actor();
        return ApiResponse.success(gateway.save(actor.schoolId(), actor.userId(), request.keyId(), request.keySecret(),
                request.webhookSecret()), "Razorpay credentials saved");
    }

    @DeleteMapping
    @PermissionRequired(SchoolGatewayService.MANAGE)
    public ApiResponse<SchoolGatewayService.Details> disconnect() {
        var actor = actor();
        return ApiResponse.success(gateway.disconnect(actor.schoolId(), actor.userId()), "Razorpay disconnected");
    }

    private AuthenticatedUser actor() {
        var actor = AuthContextHolder.get();
        if (actor == null || actor.schoolId() == null) throw new ForbiddenException("School context required");
        return actor;
    }
}
