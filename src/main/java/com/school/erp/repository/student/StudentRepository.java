package com.school.erp.repository.student;

import com.school.erp.entity.student.Student;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface StudentRepository extends JpaRepository<Student, Long> {

    @EntityGraph(attributePaths = {"school", "schoolClass", "category", "house", "family"})
    List<Student> findBySchoolId(Long schoolId);
    
    Optional<Student> findByAdmissionNo(String admissionNo);

    @EntityGraph(attributePaths = {"school", "schoolClass", "category", "house", "family"})
    Optional<Student> findBySchoolIdAndAdmissionNo(Long schoolId, String admissionNo);

    @EntityGraph(attributePaths = {"school", "schoolClass", "category", "house", "family"})
    List<Student> findAllByAdmissionNo(String admissionNo);

    @EntityGraph(attributePaths = {"school", "schoolClass", "category", "house", "family"})
    @org.springframework.data.jpa.repository.Query("SELECT s FROM Student s WHERE s.school.id = :schoolId AND " +
           "(CAST(:classId AS Long) IS NULL OR s.schoolClass.id = :classId) AND " +
           "(:search IS NULL OR :search = '' OR LOWER(s.firstName) LIKE LOWER(CONCAT('%', CAST(:search AS string), '%')) OR " +
           "LOWER(s.lastName) LIKE LOWER(CONCAT('%', CAST(:search AS string), '%')))")
    org.springframework.data.domain.Page<Student> findBySchoolIdAndSearchAndClassId(@org.springframework.data.repository.query.Param("schoolId") Long schoolId, @org.springframework.data.repository.query.Param("search") String search, @org.springframework.data.repository.query.Param("classId") Long classId, org.springframework.data.domain.Pageable pageable);

    @EntityGraph(attributePaths = {"school", "schoolClass", "category", "house", "family"})
    @org.springframework.data.jpa.repository.Query("SELECT s FROM Student s WHERE s.school.id = :schoolId AND " +
           "(CAST(:classId AS Long) IS NULL OR s.schoolClass.id = :classId) AND " +
           "(CAST(:sectionId AS Long) IS NULL OR s.sectionId = :sectionId) AND " +
           "(:search IS NULL OR :search = '' OR LOWER(s.firstName) LIKE LOWER(CONCAT('%', CAST(:search AS string), '%')) OR " +
           "LOWER(s.lastName) LIKE LOWER(CONCAT('%', CAST(:search AS string), '%')) OR " +
           "LOWER(s.name) LIKE LOWER(CONCAT('%', CAST(:search AS string), '%')) OR " +
           "LOWER(s.admissionNo) LIKE LOWER(CONCAT('%', CAST(:search AS string), '%')))")
    org.springframework.data.domain.Page<Student> findBySchoolIdAndSearchAndClassIdAndSectionId(
            @org.springframework.data.repository.query.Param("schoolId") Long schoolId,
            @org.springframework.data.repository.query.Param("search") String search,
            @org.springframework.data.repository.query.Param("classId") Long classId,
            @org.springframework.data.repository.query.Param("sectionId") Long sectionId,
            org.springframework.data.domain.Pageable pageable);

    @EntityGraph(attributePaths = {"school", "schoolClass", "category", "house", "family"})
    @org.springframework.data.jpa.repository.Query("SELECT s FROM Student s WHERE s.school.id = :schoolId AND " +
           "(s.schoolClass.id IN :classIds) AND " +
           "(:search IS NULL OR :search = '' OR LOWER(s.firstName) LIKE LOWER(CONCAT('%', CAST(:search AS string), '%')) OR " +
           "LOWER(s.lastName) LIKE LOWER(CONCAT('%', CAST(:search AS string), '%')))")
    org.springframework.data.domain.Page<Student> findBySchoolIdAndSearchAndClassIdIn(
            @org.springframework.data.repository.query.Param("schoolId") Long schoolId,
            @org.springframework.data.repository.query.Param("search") String search,
            @org.springframework.data.repository.query.Param("classIds") List<Long> classIds,
            org.springframework.data.domain.Pageable pageable);

    @EntityGraph(attributePaths = {"school", "schoolClass", "category", "house", "family"})
    @org.springframework.data.jpa.repository.Query("SELECT s FROM Student s WHERE s.school.id = :schoolId AND " +
           "(CAST(:classId AS Long) IS NULL OR s.schoolClass.id = :classId) AND (CAST(:sectionId AS Long) IS NULL OR s.sectionId = :sectionId) AND " +
           "(:search = '' OR LOWER(COALESCE(s.firstName, '')) LIKE LOWER(CONCAT('%', :search, '%')) OR " +
           "LOWER(COALESCE(s.lastName, '')) LIKE LOWER(CONCAT('%', :search, '%')) OR " +
           "LOWER(COALESCE(s.name, '')) LIKE LOWER(CONCAT('%', :search, '%')) OR LOWER(COALESCE(s.admissionNo, '')) LIKE LOWER(CONCAT('%', :search, '%'))) AND " +
           "COALESCE((SELECT SUM(COALESCE(d.amount, 0) - COALESCE(d.paidAmount, 0) - COALESCE(d.discountAmount, 0)) FROM FeeDue d WHERE d.student.id = s.id AND d.school.id = :schoolId), 0) > 0")
    org.springframework.data.domain.Page<Student> findStudentsWithBalance(
            @org.springframework.data.repository.query.Param("schoolId") Long schoolId,
            @org.springframework.data.repository.query.Param("search") String search,
            @org.springframework.data.repository.query.Param("classId") Long classId,
            @org.springframework.data.repository.query.Param("sectionId") Long sectionId,
            org.springframework.data.domain.Pageable pageable);

    @EntityGraph(attributePaths = {"school", "schoolClass", "category", "house", "family"})
    @org.springframework.data.jpa.repository.Query("SELECT s FROM Student s WHERE s.school.id = :schoolId AND s.schoolClass.id IN :classIds AND " +
           "(:search = '' OR LOWER(COALESCE(s.firstName, '')) LIKE LOWER(CONCAT('%', :search, '%')) OR " +
           "LOWER(COALESCE(s.lastName, '')) LIKE LOWER(CONCAT('%', :search, '%')) OR " +
           "LOWER(COALESCE(s.name, '')) LIKE LOWER(CONCAT('%', :search, '%')) OR LOWER(COALESCE(s.admissionNo, '')) LIKE LOWER(CONCAT('%', :search, '%'))) AND " +
           "COALESCE((SELECT SUM(COALESCE(d.amount, 0) - COALESCE(d.paidAmount, 0) - COALESCE(d.discountAmount, 0)) FROM FeeDue d WHERE d.student.id = s.id AND d.school.id = :schoolId), 0) > 0")
    org.springframework.data.domain.Page<Student> findAssignedStudentsWithBalance(
            @org.springframework.data.repository.query.Param("schoolId") Long schoolId,
            @org.springframework.data.repository.query.Param("search") String search,
            @org.springframework.data.repository.query.Param("classIds") List<Long> classIds,
            org.springframework.data.domain.Pageable pageable);

    @EntityGraph(attributePaths = {"school", "schoolClass"})
    @org.springframework.data.jpa.repository.Query("SELECT s FROM Student s WHERE s.school.id = :schoolId AND " +
           "(:classId IS NULL OR s.schoolClass.id = :classId) AND " +
           "(:sectionId IS NULL OR s.sectionId = :sectionId) " +
           "ORDER BY s.rollNumber ASC, s.firstName ASC")
    org.springframework.data.domain.Page<Student> filterStudents(
            @org.springframework.data.repository.query.Param("schoolId") Long schoolId,
            @org.springframework.data.repository.query.Param("classId") Long classId,
            @org.springframework.data.repository.query.Param("sectionId") Long sectionId,
            org.springframework.data.domain.Pageable pageable);

    @EntityGraph(attributePaths = {"school", "schoolClass", "category", "house", "family"})
    List<Student> findBySchoolIdAndSchoolClassId(Long schoolId, Long classId);

    @EntityGraph(attributePaths = {"school", "schoolClass", "category", "house", "family"})
    List<Student> findBySchoolIdAndSectionId(Long schoolId, Long sectionId);

    @EntityGraph(attributePaths = {"school", "schoolClass", "category", "house", "family"})
    List<Student> findBySchoolIdAndSchoolClassIdAndSectionId(Long schoolId, Long classId, Long sectionId);

    @EntityGraph(attributePaths = {"school", "schoolClass", "category", "house", "family"})
    List<Student> findByUserId(Long userId);
    List<Student> findByGuardianPhone(String guardianPhone);

    @EntityGraph(attributePaths = {"school", "schoolClass", "category", "house", "family"})
    Optional<Student> findByIdAndSchoolId(Long id, Long schoolId);

    @EntityGraph(attributePaths = {"school", "schoolClass"})
    List<Student> findByIdInAndSchoolId(java.util.Collection<Long> ids, Long schoolId);

    long countBySchoolId(Long schoolId);

    long countBySchoolIdAndSchoolClassId(Long schoolId, Long classId);

    long countBySchoolIdAndSchoolClassIdAndSectionId(Long schoolId, Long classId, Long sectionId);

    long countByHouseId(Long houseId);

    List<Student> findBySchoolIdAndHouseId(Long schoolId, Long houseId);

    List<Student> findByFamilyId(Long familyId);

    long countByFamilyId(Long familyId);

    long countByHouseIdAndGender(Long houseId, String gender);

    @org.springframework.data.jpa.repository.Query("""
            SELECT s.house.id,
                   COUNT(s),
                   SUM(CASE WHEN UPPER(s.gender) = 'MALE' THEN 1L ELSE 0L END),
                   SUM(CASE WHEN UPPER(s.gender) = 'FEMALE' THEN 1L ELSE 0L END)
            FROM Student s
            WHERE s.school.id = :schoolId AND s.house IS NOT NULL
            GROUP BY s.house.id
            """)
    List<Object[]> countStudentStatsByHouseForSchool(@org.springframework.data.repository.query.Param("schoolId") Long schoolId);

    @org.springframework.data.jpa.repository.Query("SELECT COUNT(s) FROM Student s WHERE s.school.id = :schoolId AND extract(month from s.admissionDate) = :month AND extract(year from s.admissionDate) = :year")
    long countNewAdmissionsBySchoolAndMonthAndYear(@org.springframework.data.repository.query.Param("schoolId") Long schoolId, @org.springframework.data.repository.query.Param("month") int month, @org.springframework.data.repository.query.Param("year") int year);

    @org.springframework.data.jpa.repository.Query("SELECT s FROM Student s LEFT JOIN FETCH s.schoolClass WHERE s.school.id = :schoolId AND extract(month from s.dateOfBirth) = :month AND extract(day from s.dateOfBirth) = :day")
    List<Student> findStudentsWithBirthdayToday(@org.springframework.data.repository.query.Param("schoolId") Long schoolId, @org.springframework.data.repository.query.Param("month") int month, @org.springframework.data.repository.query.Param("day") int day);

    @org.springframework.data.jpa.repository.Query("SELECT c.id, c.name, COUNT(s.id) FROM SchoolClass c LEFT JOIN Student s ON s.schoolClass.id = c.id AND s.school.id = :schoolId WHERE c.school.id = :schoolId GROUP BY c.id, c.name ORDER BY c.name ASC")
    List<Object[]> countStudentsPerClass(@org.springframework.data.repository.query.Param("schoolId") Long schoolId);
}
