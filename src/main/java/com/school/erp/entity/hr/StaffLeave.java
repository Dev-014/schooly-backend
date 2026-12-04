package com.school.erp.entity.hr;

import com.school.erp.entity.superadmin.School;
import com.school.erp.entity.hr.Staff;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import java.time.LocalDate;
import java.math.BigDecimal;

@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "staff_leaves")
public class StaffLeave {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "school_id", nullable = false)
    private School school;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "staff_id", nullable = false)
    private Staff staff;

    @Column(name = "leave_type_id", nullable = false)
    private Long leaveTypeId;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date", nullable = false)
    private LocalDate endDate;

    @Column(name = "number_of_days", nullable = false)
    private BigDecimal numberOfDays;

    @Column(name = "reason", columnDefinition = "TEXT")
    private String reason;

    @Column(name = "status")
    private String status = "PENDING";

    @Column(name = "approved_by")
    private Long approvedBy;

    @Column(name = "reply")
    private String reply;

    @Column(name = "attachment_file_id")
    private java.util.UUID attachmentFileId;

    @Column(name = "attachment_file_name")
    private String attachmentFileName;

    @Column(name = "attachment_url")
    private String attachmentUrl;

    @Column(name = "day_type")
    private String dayType = "FULL_DAY";

    @Column(name = "is_unpaid")
    private Boolean isUnpaid = false;

    @Column(name = "approver_staff_id")
    private Long approverStaffId;

    @Column(name = "approved_at")
    private java.time.LocalDateTime approvedAt;

    @Column(name = "rejection_reason", columnDefinition = "TEXT")
    private String rejectionReason;

    @Column(name = "current_approval_level")
    private Integer currentApprovalLevel = 1;

    @Column(name = "unpaid_days")
    private java.math.BigDecimal unpaidDays = java.math.BigDecimal.ZERO;
}
