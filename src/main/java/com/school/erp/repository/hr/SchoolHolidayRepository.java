package com.school.erp.repository.hr;

import com.school.erp.entity.hr.SchoolHoliday;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface SchoolHolidayRepository extends JpaRepository<SchoolHoliday, Long> {

    List<SchoolHoliday> findBySchoolIdAndStatusOrderByHolidayDateAsc(Long schoolId, String status);

    Optional<SchoolHoliday> findByIdAndSchoolId(Long id, Long schoolId);

    @Query("""
        SELECT h FROM SchoolHoliday h
        WHERE h.school.id = :schoolId
          AND UPPER(h.status) = 'ACTIVE'
          AND h.holidayDate <= :endDate
          AND COALESCE(h.endDate, h.holidayDate) >= :startDate
        ORDER BY h.holidayDate ASC
    """)
    List<SchoolHoliday> findActiveOverlapping(
            @Param("schoolId") Long schoolId,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate
    );
}
