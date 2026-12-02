package com.school.erp.repository.hr;

import com.school.erp.entity.hr.LeaveApprovalConfig;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface LeaveApprovalConfigRepository extends JpaRepository<LeaveApprovalConfig, Long> {
    List<LeaveApprovalConfig> findBySchoolIdOrderByApprovalLevelAscIdAsc(Long schoolId);
    List<LeaveApprovalConfig> findBySchoolIdAndIsActiveTrueOrderByApprovalLevelAscIdAsc(Long schoolId);
}
