package com.school.erp.repository.student;

import com.school.erp.entity.student.StudentLeave;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.time.LocalDate;

@Repository
public interface StudentLeaveRepository extends JpaRepository<StudentLeave, Long> {
    List<StudentLeave> findBySchoolId(Long schoolId);
    List<StudentLeave> findBySchoolIdAndStudentId(Long schoolId, Long studentId);
    List<StudentLeave> findBySchoolIdAndStudentIdAndFromDateLessThanEqualAndToDateGreaterThanEqual(Long schoolId, Long studentId, LocalDate endDate, LocalDate startDate);
    List<StudentLeave> findBySchoolIdAndStudentSchoolClassIdAndFromDateLessThanEqualAndToDateGreaterThanEqual(Long schoolId, Long classId, LocalDate endDate, LocalDate startDate);
    List<StudentLeave> findBySchoolIdAndStudentSchoolClassIdAndStudentSectionIdAndFromDateLessThanEqualAndToDateGreaterThanEqual(Long schoolId, Long classId, Long sectionId, LocalDate endDate, LocalDate startDate);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<StudentLeave> findByIdAndSchoolId(Long id, Long schoolId);
    long countBySchoolIdAndStatus(Long schoolId, String status);
}
