package com.school.erp.repository.frontoffice;

import com.school.erp.entity.frontoffice.FrontOfficeComplainType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface FrontOfficeComplainTypeRepository extends JpaRepository<FrontOfficeComplainType, Long> {
    List<FrontOfficeComplainType> findBySchoolIdOrderByIdDesc(Long schoolId);
    Optional<FrontOfficeComplainType> findByIdAndSchoolId(Long id, Long schoolId);
}
