package com.school.erp.dto.hr;

import lombok.Data;

import java.time.LocalDate;

@Data
public class DeactivateStaffRequest {
    private LocalDate inactiveDate;
    private String reason;
    private String remarks;
}
