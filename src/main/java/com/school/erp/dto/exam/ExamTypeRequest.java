package com.school.erp.dto.exam;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class ExamTypeRequest {

    @NotBlank(message = "Exam type name is required")
    @Size(max = 150, message = "Exam type name must not exceed 150 characters")
    private String name;

    @Size(max = 255, message = "Description must not exceed 255 characters")
    private String description;

    private Boolean isActive = true;

    private Integer displayOrder = 1;
}
