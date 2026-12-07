package com.school.erp.repository.hr;

import com.school.erp.entity.hr.Staff;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface StaffRepository extends JpaRepository<Staff, Long>, org.springframework.data.jpa.repository.JpaSpecificationExecutor<Staff> {

    List<Staff> findBySchoolId(Long schoolId);
    List<Staff> findByIdInAndSchoolId(java.util.Collection<Long> ids, Long schoolId);

    Optional<Staff> findByIdAndSchoolId(Long id, Long schoolId);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("SELECT s FROM Staff s WHERE s.id = :id AND s.school.id = :schoolId")
    Optional<Staff> findForActivation(Long id, Long schoolId);

    Optional<Staff> findBySchoolIdAndUserId(Long schoolId, Long userId);

    Optional<Staff> findByUserId(Long userId);

    long countBySchoolId(Long schoolId);

    @org.springframework.data.jpa.repository.Query(
            "SELECT s FROM Staff s WHERE s.school.id = :schoolId AND s.dateOfBirth IS NOT NULL " +
            "AND extract(month from s.dateOfBirth) = :month AND extract(day from s.dateOfBirth) = :day"
    )
    List<Staff> findStaffWithBirthdayToday(
            @org.springframework.data.repository.query.Param("schoolId") Long schoolId,
            @org.springframework.data.repository.query.Param("month") int month,
            @org.springframework.data.repository.query.Param("day") int day
    );
}
