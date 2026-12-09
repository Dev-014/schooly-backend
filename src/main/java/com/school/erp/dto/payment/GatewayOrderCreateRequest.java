package com.school.erp.dto.payment;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.util.List;

public record GatewayOrderCreateRequest(
        @NotNull(message = "studentId is required")
        Long studentId,

        Long schoolId,

        @NotNull(message = "feeDueIds is required")
        List<Long> feeDueIds,

        @NotNull(message = "totalAmount is required")
        @DecimalMin(value = "1.00", inclusive = true, message = "totalAmount must be at least ₹1.00 (100 paise)")
        BigDecimal totalAmount,

        String currency
) {}
