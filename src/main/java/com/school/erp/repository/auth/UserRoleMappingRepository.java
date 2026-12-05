package com.school.erp.repository.auth;

import com.school.erp.entity.auth.UserRoleMapping;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface UserRoleMappingRepository extends JpaRepository<UserRoleMapping, Long> {
    List<UserRoleMapping> findBySchoolIdAndUserIdAndIsActiveTrue(Long schoolId, Long userId);
    List<UserRoleMapping> findBySchoolIdAndUserId(Long schoolId, Long userId);
    List<UserRoleMapping> findBySchoolIdAndRoleIdAndIsActiveTrue(Long schoolId, String roleId);
    List<UserRoleMapping> findByUserIdAndIsActiveTrue(Long userId);
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"user", "role"})
    List<UserRoleMapping> findBySchoolIdAndUserIdInAndIsActiveTrue(Long schoolId, List<Long> userIds);

    @org.springframework.data.jpa.repository.Query("SELECT m.role.id, COUNT(m.id) FROM UserRoleMapping m WHERE m.schoolId = :schoolId AND m.isActive = true GROUP BY m.role.id")
    List<Object[]> countActiveUsersByRoleForSchool(@org.springframework.data.repository.query.Param("schoolId") Long schoolId);
}
