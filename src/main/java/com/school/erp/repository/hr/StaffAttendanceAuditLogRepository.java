package com.school.erp.repository.hr;

import com.school.erp.entity.hr.StaffAttendanceAuditLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;

@Repository
public interface StaffAttendanceAuditLogRepository extends JpaRepository<StaffAttendanceAuditLog, Long> {
    List<StaffAttendanceAuditLog> findBySchoolIdOrderByChangedAtDesc(Long schoolId);
    List<StaffAttendanceAuditLog> findBySchoolIdAndAttendanceDateOrderByChangedAtDesc(Long schoolId, LocalDate attendanceDate);
}
