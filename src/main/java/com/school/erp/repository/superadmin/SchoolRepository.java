package com.school.erp.repository.superadmin;

import com.school.erp.entity.superadmin.School;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface SchoolRepository extends JpaRepository<School, Long> {

    Optional<School> findByCode(String code);

    Optional<School> findByCodeIgnoreCase(String code);

    Optional<School> findBySubdomainIgnoreCase(String subdomain);

    boolean existsByCode(String code);
}
