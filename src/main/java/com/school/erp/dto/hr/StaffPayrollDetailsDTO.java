package com.school.erp.dto.hr;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StaffPayrollDetailsDTO {
    private Long id;
    private Long staffId;
    private BigDecimal basicSalary;
    private BigDecimal hra;
    private BigDecimal ta;
    private BigDecimal da;
    private BigDecimal specialAllowance;
    private BigDecimal pf;
    private String epfNumber;
    private BigDecimal tds;
    private BigDecimal esic;
    private BigDecimal otherDeductions;
    private String daType;
    private BigDecimal daValue;
    private String pfType;
    private BigDecimal pfValue;
    private String tdsType;
    private BigDecimal tdsValue;
    private String esicType;
    private BigDecimal esicValue;
}
