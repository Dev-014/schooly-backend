package com.school.erp.repository.certificate;

import com.school.erp.entity.certificate.IdCardConfiguration;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface IdCardConfigurationRepository extends JpaRepository<IdCardConfiguration, Long> {
    Optional<IdCardConfiguration> findBySchoolId(Long schoolId);
}
