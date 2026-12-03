package com.school.erp.repository.auth;

import com.school.erp.entity.auth.UserRole;
import com.school.erp.entity.auth.UserSchoolRole;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface UserSchoolRoleRepository extends JpaRepository<UserSchoolRole, Long> {

    @EntityGraph(attributePaths = {"school"})
    List<UserSchoolRole> findByUserIdAndStatusIgnoreCase(Long userId, String status);

    @EntityGraph(attributePaths = {"school"})
    List<UserSchoolRole> findByUserIdInAndStatusIgnoreCase(java.util.Collection<Long> userIds, String status);

    @EntityGraph(attributePaths = {"school"})
    Optional<UserSchoolRole> findByUserIdAndSchoolIdAndStatusIgnoreCase(Long userId, Long schoolId, String status);

    @EntityGraph(attributePaths = {"school"})
    List<UserSchoolRole> findByUserIdAndSchoolId(Long userId, Long schoolId);

    boolean existsByUserIdAndSchoolIdAndRoleAndStatusIgnoreCase(Long userId, Long schoolId, UserRole role, String status);

    @EntityGraph(attributePaths = {"user"})
    List<UserSchoolRole> findBySchoolIdAndRoleAndStatusIgnoreCase(Long schoolId, UserRole role, String status);

    @EntityGraph(attributePaths = {"school"})
    Optional<UserSchoolRole> findByUserIdAndSchoolIdAndRoleAndStatusIgnoreCase(Long userId, Long schoolId, UserRole role, String status);

    @EntityGraph(attributePaths = {"user"})
    List<UserSchoolRole> findByRole(UserRole role);
}
