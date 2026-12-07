package com.school.erp.repository.academic;

import com.school.erp.entity.academic.SchoolClass;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SchoolClassRepository extends JpaRepository<SchoolClass, Long> {

    List<SchoolClass> findBySchoolId(Long schoolId);
    List<SchoolClass> findBySchoolIdAndNameContainingIgnoreCase(Long schoolId, String name);

    Optional<SchoolClass> findByIdAndSchoolId(Long id, Long schoolId);
}
