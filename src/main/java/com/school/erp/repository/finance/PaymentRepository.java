package com.school.erp.repository.finance;

import com.school.erp.entity.finance.Payment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

    List<Payment> findBySchoolId(Long schoolId);
    Page<Payment> findBySchoolId(Long schoolId, Pageable pageable);
    Page<Payment> findBySchoolIdOrderByCreatedAtDescIdDesc(Long schoolId, Pageable pageable);
    Page<Payment> findBySchoolIdAndStudentId(Long schoolId, Long studentId, Pageable pageable);
    Page<Payment> findBySchoolIdAndVerificationStatusOrderByCreatedAtDesc(Long schoolId, String verificationStatus, Pageable pageable);

    java.util.Optional<Payment> findByGatewayOrderId(String gatewayOrderId);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select p from Payment p where p.id = :id")
    java.util.Optional<Payment> lockById(Long id);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    java.util.Optional<Payment> findByGatewayOrderIdAndGatewayCredentialId(String orderId, java.util.UUID credentialId);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    java.util.Optional<Payment> findByGatewayOrderIdAndGatewayCredentialIdIsNull(String orderId);
    java.util.Optional<Payment> findByGatewayPaymentId(String gatewayPaymentId);

    @Query("SELECT p FROM Payment p WHERE p.school.id = :schoolId AND " +
           "(:search IS NULL OR LOWER(CONCAT(COALESCE(p.student.firstName, ''), ' ', COALESCE(p.student.lastName, ''))) LIKE LOWER(CONCAT('%', CAST(:search AS string), '%')) OR " +
           "LOWER(COALESCE(p.student.firstName, '')) LIKE LOWER(CONCAT('%', CAST(:search AS string), '%')) OR " +
           "LOWER(COALESCE(p.student.lastName, '')) LIKE LOWER(CONCAT('%', CAST(:search AS string), '%')) OR " +
           "LOWER(COALESCE(p.receiptNumber, '')) LIKE LOWER(CONCAT('%', CAST(:search AS string), '%')) OR " +
           "LOWER(COALESCE(p.student.admissionNo, '')) LIKE LOWER(CONCAT('%', CAST(:search AS string), '%')) OR " +
           "LOWER(COALESCE(p.paymentMode, '')) LIKE LOWER(CONCAT('%', CAST(:search AS string), '%'))) " +
           "ORDER BY p.createdAt DESC, p.id DESC")
    Page<Payment> findBySchoolIdAndSearch(@Param("schoolId") Long schoolId, @Param("search") String search, Pageable pageable);



    @Query("""
            select coalesce(sum(p.amount), 0)
            from Payment p
            where p.school.id = :schoolId
              and extract(month from p.createdAt) = :month
              and extract(year from p.createdAt) = :year
            """)
    BigDecimal sumAmountBySchoolAndMonthAndYear(
            @Param("schoolId") Long schoolId,
            @Param("month") int month,
            @Param("year") int year
    );

    @Query("""
            select cast(extract(month from p.createdAt) as integer), coalesce(sum(p.amount), 0)
            from Payment p
            where p.school.id = :schoolId
              and extract(year from p.createdAt) = :year
            group by extract(month from p.createdAt)
            """)
    List<Object[]> sumMonthlyAmountBySchoolAndYear(
            @Param("schoolId") Long schoolId,
            @Param("year") int year
    );

    @Query("SELECT p.paymentMode, COALESCE(SUM(p.amount), 0), COUNT(p) FROM Payment p WHERE p.school.id = :schoolId GROUP BY p.paymentMode")
    List<Object[]> sumAmountByPaymentMode(@Param("schoolId") Long schoolId);
}
