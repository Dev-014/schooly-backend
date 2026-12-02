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
@Table(name = "staff_leave_approval_logs")
public class StaffLeaveApprovalLog {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "school_id", nullable = false)
    private Long schoolId;

    @Column(name = "staff_leave_id", nullable = false)
    private Long staffLeaveId;

    @Column(name = "approval_level", nullable = false)
    private Integer approvalLevel = 1;

    @Column(name = "action", nullable = false)
    private String action; // SUBMITTED, APPROVED, REJECTED

    @Column(name = "actor_user_id")
    private Long actorUserId;

    @Column(name = "actor_staff_id")
    private Long actorStaffId;

    @Column(name = "actor_name")
    private String actorName;

    @Column(name = "comments", columnDefinition = "TEXT")
    private String comments;

    @Column(name = "acted_at", nullable = false)
    private LocalDateTime actedAt = LocalDateTime.now();
}
