package com.school.erp.dto.exam;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.AssertTrue;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;

@Data
public class GradeScaleRequest {

    @NotBlank(message = "Grade name is required")
    private String name;

    private BigDecimal gradePoint = BigDecimal.ZERO;

    private String targetClass = "All Classes";

    @NotNull(message = "Percentage from is required")
    @DecimalMin("0")
    @DecimalMax("100")
    private BigDecimal percentFrom;

    @NotNull(message = "Percentage to is required")
    @DecimalMin("0")
    @DecimalMax("100")
    private BigDecimal percentTo;

    private String description;

    private String status = "ACTIVE";

    private Integer orderNo = 1;
    @AssertTrue(message = "Percentage from must be less than or equal to percentage to")
    @JsonIgnore
    public boolean isValidPercentageRange() {
        return percentFrom == null || percentTo == null || percentFrom.compareTo(percentTo) <= 0;
    }
}
