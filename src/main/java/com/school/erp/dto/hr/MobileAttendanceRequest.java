package com.school.erp.dto.hr;

import lombok.Data;

@Data
public class MobileAttendanceRequest {
    private Double latitude;
    private Double longitude;
    private String locationAddress;
    private String action; // CHECK_IN or CHECK_OUT
    private String notes;
}
