package com.school.erp.repository.exam;

import com.school.erp.entity.exam.ExamType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ExamTypeRepository extends JpaRepository<ExamType, Long> {

    List<ExamType> findBySchoolIdOrderByDisplayOrderAscNameAsc(Long schoolId);

    List<ExamType> findBySchoolIdAndIsActiveTrueOrderByDisplayOrderAscNameAsc(Long schoolId);

    Optional<ExamType> findByIdAndSchoolId(Long id, Long schoolId);

    Optional<ExamType> findBySchoolIdAndNameIgnoreCase(Long schoolId, String name);

    boolean existsBySchoolIdAndNameIgnoreCase(Long schoolId, String name);

    boolean existsBySchoolIdAndNameIgnoreCaseAndIdNot(Long schoolId, String name, Long id);
}
