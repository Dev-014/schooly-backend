package com.school.erp.repository.finance;

import com.school.erp.entity.finance.FeeStructure;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface FeeStructureRepository extends JpaRepository<FeeStructure, Long> {
    List<FeeStructure> findBySchoolId(Long schoolId);
    List<FeeStructure> findBySchoolIdAndAcademicYearId(Long schoolId, Long academicYearId);
    List<FeeStructure> findBySchoolIdAndNameContainingIgnoreCase(Long schoolId, String name);
    List<FeeStructure> findBySchoolIdAndAcademicYearIdAndNameContainingIgnoreCase(Long schoolId, Long academicYearId, String name);
}
