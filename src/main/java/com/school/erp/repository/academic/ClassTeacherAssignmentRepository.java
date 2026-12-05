package com.school.erp.repository.academic;

import com.school.erp.entity.academic.ClassTeacherAssignment;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ClassTeacherAssignmentRepository extends JpaRepository<ClassTeacherAssignment, Long> {
    List<ClassTeacherAssignment> findBySchoolIdAndAcademicYearId(Long schoolId, Long academicYearId);
    List<ClassTeacherAssignment> findBySchoolIdAndAcademicYearIdAndStatus(Long schoolId, Long academicYearId, String status);
    Optional<ClassTeacherAssignment> findBySchoolIdAndSectionIdAndAcademicYearIdAndStatus(Long schoolId, Long sectionId, Long academicYearId, String status);
    Optional<ClassTeacherAssignment> findByIdAndSchoolId(Long id, Long schoolId);
    @EntityGraph(attributePaths = {"staff", "schoolClass", "section"})
    List<ClassTeacherAssignment> findBySchoolIdAndStatus(Long schoolId, String status);
    List<ClassTeacherAssignment> findByStaffIdAndStatus(Long staffId, String status);

    @EntityGraph(attributePaths = {"school", "schoolClass", "section", "academicYear"})
    List<ClassTeacherAssignment> findBySchoolIdAndStaffIdAndStatus(Long schoolId, Long staffId, String status);
    boolean existsBySchoolIdAndStaffIdAndSchoolClassIdAndSectionIdAndStatus(Long schoolId, Long staffId, Long classId, Long sectionId, String status);
    boolean existsBySchoolIdAndStaffIdAndSchoolClassIdAndSectionIsNullAndStatus(Long schoolId, Long staffId, Long classId, String status);
    boolean existsBySchoolIdAndStaffIdAndSchoolClassIdAndStatus(Long schoolId, Long staffId, Long classId, String status);
}


