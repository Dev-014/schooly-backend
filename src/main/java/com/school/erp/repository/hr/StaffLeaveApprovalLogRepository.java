package com.school.erp.repository.hr;

import com.school.erp.entity.hr.StaffLeaveApprovalLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface StaffLeaveApprovalLogRepository extends JpaRepository<StaffLeaveApprovalLog, Long> {
    List<StaffLeaveApprovalLog> findByStaffLeaveIdOrderByActedAtAsc(Long staffLeaveId);
}
