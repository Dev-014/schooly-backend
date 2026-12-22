package com.school.erp.dto.hr;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SchoolHolidayDTO {
    private Long id;
    private Long schoolId;
    private String name;
    private LocalDate holidayDate;
    private LocalDate endDate;
    private String holidayType;
    private String description;
    private Boolean isPaid;
    private String status;
}
