package com.school.erp.entity.hr;

import com.school.erp.entity.superadmin.School;
import com.school.erp.entity.hr.Staff;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "staff_payrolls")
public class StaffPayroll {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "school_id", nullable = false)
    private School school;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "staff_id", nullable = false)
    private Staff staff;

    @Column(name = "payroll_month", nullable = false)
    private String payrollMonth;

    @Column(name = "payroll_year", nullable = false)
    private Integer payrollYear;

    @Column(name = "basic_salary", nullable = false)
    private BigDecimal basicSalary;

    @Column(name = "total_earnings", nullable = false)
    private BigDecimal totalEarnings;

    @Column(name = "total_deductions", nullable = false)
    private BigDecimal totalDeductions;

    @Column(name = "net_payable_salary", nullable = false)
    private BigDecimal netPayableSalary;

    @Column(name = "status")
    private String status = "PENDING";

    @Column(name = "payment_date")
    private LocalDate paymentDate;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "details_json", columnDefinition = "jsonb")
    private String detailsJson;

    @Column(name = "working_days")
    private Integer workingDays = 30;

    @Column(name = "payable_days")
    private BigDecimal payableDays = BigDecimal.valueOf(30);

    @Column(name = "absent_days")
    private BigDecimal absentDays = BigDecimal.ZERO;

    @Column(name = "unpaid_leave_days")
    private BigDecimal unpaidLeaveDays = BigDecimal.ZERO;

    @Column(name = "leave_deduction")
    private BigDecimal leaveDeduction = BigDecimal.ZERO;

    @Column(name = "advance_deduction")
    private BigDecimal advanceDeduction = BigDecimal.ZERO;

    @Column(name = "hra")
    private BigDecimal hra = BigDecimal.ZERO;

    @Column(name = "da")
    private BigDecimal da = BigDecimal.ZERO;

    @Column(name = "ta")
    private BigDecimal ta = BigDecimal.ZERO;

    @Column(name = "special_allowance")
    private BigDecimal specialAllowance = BigDecimal.ZERO;

    @Column(name = "pf")
    private BigDecimal pf = BigDecimal.ZERO;

    @Column(name = "tds")
    private BigDecimal tds = BigDecimal.ZERO;

    @Column(name = "esic")
    private BigDecimal esic = BigDecimal.ZERO;

    @Column(name = "other_deductions")
    private BigDecimal otherDeductions = BigDecimal.ZERO;

    @Column(name = "finalized_at")
    private java.time.LocalDateTime finalizedAt;

    @Column(name = "finalized_by")
    private Long finalizedBy;

    @Column(name = "is_reversed")
    private Boolean isReversed = false;

    @Column(name = "reversed_at")
    private java.time.LocalDateTime reversedAt;

    @Column(name = "reversed_by")
    private Long reversedBy;

    @Column(name = "reversal_reason", columnDefinition = "TEXT")
    private String reversalReason;
}
