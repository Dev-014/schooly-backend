package com.school.erp.repository.finance;

import com.school.erp.entity.finance.FeeInvoice;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface FeeInvoiceRepository extends JpaRepository<FeeInvoice, Long> {

    List<FeeInvoice> findBySchoolId(Long schoolId);

    List<FeeInvoice> findBySchoolIdAndStudentId(Long schoolId, Long studentId);

    Optional<FeeInvoice> findByIdAndSchoolId(Long id, Long schoolId);

    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("UPDATE FeeInvoice i SET i.feeStructure = null WHERE i.feeStructure.id = :feeStructureId")
    void clearFeeStructureReference(@org.springframework.data.repository.query.Param("feeStructureId") Long feeStructureId);
}
