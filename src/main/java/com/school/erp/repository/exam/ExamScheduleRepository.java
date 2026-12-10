package com.school.erp.repository.exam;

import com.school.erp.entity.exam.ExamSchedule;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface ExamScheduleRepository extends JpaRepository<ExamSchedule, Long> {

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM ExamSchedule s WHERE s.school.id = :schoolId AND s.id = :id")
    Optional<ExamSchedule> lockSitting(@Param("schoolId") Long schoolId, @Param("id") Long id);

    Optional<ExamSchedule> findByIdAndSchoolId(Long id, Long schoolId);

    @Query(value = "SELECT s FROM ExamSchedule s " +
           "JOIN FETCH s.schoolClass c " +
           "LEFT JOIN FETCH s.section sec " +
           "JOIN FETCH s.subject sub " +
           "JOIN FETCH s.examSetup setup " +
           "WHERE s.school.id = :schoolId " +
           "AND (:examSetupId IS NULL OR s.examSetup.id = :examSetupId) " +
           "AND (:classId IS NULL OR s.schoolClass.id = :classId) " +
           "AND (:sectionId IS NULL OR s.section IS NULL OR s.section.id = :sectionId) " +
           "AND (:search IS NULL OR LOWER(sub.name) LIKE LOWER(CONCAT('%', CAST(:search AS string), '%')) OR LOWER(sub.code) LIKE LOWER(CONCAT('%', CAST(:search AS string), '%'))) " +
           "ORDER BY s.examDate ASC, s.startTime ASC",
           countQuery = "SELECT COUNT(s) FROM ExamSchedule s WHERE s.school.id = :schoolId " +
           "AND (:examSetupId IS NULL OR s.examSetup.id = :examSetupId) " +
           "AND (:classId IS NULL OR s.schoolClass.id = :classId) " +
           "AND (:sectionId IS NULL OR s.section IS NULL OR s.section.id = :sectionId) " +
           "AND (:search IS NULL OR LOWER(s.subject.name) LIKE LOWER(CONCAT('%', CAST(:search AS string), '%')) OR LOWER(s.subject.code) LIKE LOWER(CONCAT('%', CAST(:search AS string), '%')))")
    Page<ExamSchedule> filterSchedules(
            @Param("schoolId") Long schoolId,
            @Param("examSetupId") Long examSetupId,
            @Param("classId") Long classId,
            @Param("sectionId") Long sectionId,
            @Param("search") String search,
            Pageable pageable);

    List<ExamSchedule> findBySchoolIdAndExamSetupIdAndSchoolClassIdOrderByExamDateAscStartTimeAsc(
            Long schoolId, Long examSetupId, Long classId);

    long countBySchoolIdAndExamDateGreaterThanEqual(Long schoolId, LocalDate fromDate);

    @Query("SELECT COUNT(DISTINCT s.subject.id) FROM ExamSchedule s WHERE s.school.id = :schoolId")
    long countDistinctSubjectsBySchoolId(@Param("schoolId") Long schoolId);

    Optional<ExamSchedule> findBySchoolIdAndExamSetupIdAndSchoolClassIdAndSectionIdAndSubjectId(
            Long schoolId, Long examSetupId, Long classId, Long sectionId, Long subjectId);

    @Query("SELECT s FROM ExamSchedule s WHERE s.school.id = :schoolId " +
           "AND s.examSetup.id = :examSetupId " +
           "AND s.schoolClass.id = :classId " +
           "AND s.subject.id = :subjectId " +
           "AND ((:sectionId IS NULL AND s.section IS NULL) OR s.section.id = :sectionId)")
    List<ExamSchedule> findMatchingSchedules(
            @Param("schoolId") Long schoolId,
            @Param("examSetupId") Long examSetupId,
            @Param("classId") Long classId,
            @Param("sectionId") Long sectionId,
            @Param("subjectId") Long subjectId);
            
    @Query("SELECT s FROM ExamSchedule s WHERE s.school.id = :schoolId " +
           "AND (:termId IS NULL OR s.examSetup.term.id = :termId) " +
           "AND (:examSetupId IS NULL OR s.examSetup.id = :examSetupId) " +
           "AND (:classId IS NULL OR s.schoolClass.id = :classId) " +
           "AND (:sectionId IS NULL OR s.section IS NULL OR s.section.id = :sectionId) " +
           "AND (:subjectId IS NULL OR s.subject.id = :subjectId) " +
           "ORDER BY s.examDate DESC, s.startTime DESC")
    List<ExamSchedule> findSchedulesForAttendanceSummary(
            @Param("schoolId") Long schoolId,
            @Param("termId") Long termId,
            @Param("examSetupId") Long examSetupId,
            @Param("classId") Long classId,
            @Param("sectionId") Long sectionId,
            @Param("subjectId") Long subjectId);
            
    List<ExamSchedule> findBySchoolIdAndExamSetupId(Long schoolId, Long examSetupId);

    @Query("SELECT COUNT(e) FROM ExamSchedule e WHERE e.school.id = :schoolId AND e.examSetup.id = :examSetupId")
    int countBySchoolIdAndExamSetupId(@Param("schoolId") Long schoolId, @Param("examSetupId") Long examSetupId);
}
