package com.school.erp.repository.hr;

import com.school.erp.entity.hr.StaffPayrollAuditLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface StaffPayrollAuditLogRepository extends JpaRepository<StaffPayrollAuditLog, Long> {
    List<StaffPayrollAuditLog> findBySchoolIdOrderByCreatedAtDesc(Long schoolId);
    List<StaffPayrollAuditLog> findByPayrollIdOrderByCreatedAtDesc(Long payrollId);
}
