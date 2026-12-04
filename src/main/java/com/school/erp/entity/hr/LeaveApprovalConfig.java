package com.school.erp.entity.hr;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "leave_approval_configs")
public class LeaveApprovalConfig {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "school_id", nullable = false)
    private Long schoolId;

    @Column(name = "approval_level", nullable = false)
    private Integer approvalLevel = 1;

    @Column(name = "approver_type", nullable = false)
    private String approverType; // ROLE or STAFF

    @Column(name = "role_id")
    private String roleId;

    @Column(name = "staff_id")
    private Long staffId;

    @Column(name = "department_id")
    private Long departmentId;

    @Column(name = "responsibilities")
    private String responsibilities;

    @Column(name = "is_active", nullable = false)
    private Boolean isActive = true;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt = LocalDateTime.now();
}
