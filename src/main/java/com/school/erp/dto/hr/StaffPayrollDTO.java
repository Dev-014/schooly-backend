package com.school.erp.dto.hr;

import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDate;

@Data
public class StaffPayrollDTO {
    private Long id;
    private Long schoolId;
    private Long staffId;
    private String staffName;
    private String payrollMonth;
    private Integer payrollYear;
    private BigDecimal basicSalary;
    private BigDecimal totalEarnings;
    private BigDecimal totalDeductions;
    private BigDecimal netPayableSalary;
    private String status;
    private LocalDate paymentDate;
    private Integer workingDays;
    private BigDecimal payableDays;
    private BigDecimal absentDays;
    private BigDecimal unpaidLeaveDays;
    private BigDecimal leaveDeduction;
    private BigDecimal advanceDeduction;
    private BigDecimal hra;
    private BigDecimal da;
    private BigDecimal ta;
    private BigDecimal specialAllowance;
    private BigDecimal pf;
    private BigDecimal tds;
    private BigDecimal esic;
    private BigDecimal otherDeductions;
    private Boolean isReversed;
    private String reversalReason;
}
