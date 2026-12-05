package com.school.erp.service.student;

import com.school.erp.dto.student.StudentHouseRequest;
import com.school.erp.dto.student.StudentHouseResponse;
import com.school.erp.dto.student.StudentResponse;
import com.school.erp.entity.superadmin.School;
import com.school.erp.entity.student.Student;
import com.school.erp.entity.student.StudentHouse;
import com.school.erp.exception.ResourceNotFoundException;
import com.school.erp.repository.superadmin.SchoolRepository;
import com.school.erp.repository.student.StudentHouseRepository;
import com.school.erp.repository.student.StudentRepository;
import com.school.erp.security.AuthContextService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional(readOnly = true)
public class StudentHouseService {

    private final StudentHouseRepository houseRepository;
    private final SchoolRepository schoolRepository;
    private final StudentRepository studentRepository;
    private final AuthContextService authContextService;

    public StudentHouseService(StudentHouseRepository houseRepository, SchoolRepository schoolRepository, StudentRepository studentRepository, AuthContextService authContextService) {
        this.houseRepository = houseRepository;
        this.schoolRepository = schoolRepository;
        this.studentRepository = studentRepository;
        this.authContextService = authContextService;
    }

    public List<StudentHouseResponse> getAllHouses(Long schoolId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        List<StudentHouse> houses = houseRepository.findBySchoolId(effectiveSchoolId);
        if (houses.isEmpty()) {
            return List.of();
        }
        java.util.Map<Long, long[]> statsByHouseId = new java.util.HashMap<>();
        for (Object[] row : studentRepository.countStudentStatsByHouseForSchool(effectiveSchoolId)) {
            Long houseId = ((Number) row[0]).longValue();
            long total = ((Number) row[1]).longValue();
            long boys = row[2] != null ? ((Number) row[2]).longValue() : 0L;
            long girls = row[3] != null ? ((Number) row[3]).longValue() : 0L;
            statsByHouseId.put(houseId, new long[]{total, boys, girls});
        }
        return houses.stream()
                .map(house -> {
                    long[] counts = statsByHouseId.getOrDefault(house.getId(), new long[]{0L, 0L, 0L});
                    return toResponse(house, counts[0], counts[1], counts[2]);
                })
                .toList();
    }

    @Transactional
    public StudentHouseResponse createHouse(StudentHouseRequest request) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(request.schoolId());
        School school = schoolRepository.findById(effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("School not found"));

        StudentHouse house = new StudentHouse();
        house.setSchool(school);
        house.setName(request.name());
        house.setColorCode(request.colorCode());
        house.setDescription(request.description());

        return toResponse(houseRepository.save(house));
    }

    @Transactional
    public StudentHouseResponse updateHouse(Long id, StudentHouseRequest request) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(request.schoolId());
        StudentHouse house = houseRepository.findByIdAndSchoolId(id, effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("House not found"));

        house.setName(request.name());
        house.setColorCode(request.colorCode());
        house.setDescription(request.description());

        return toResponse(houseRepository.save(house));
    }

    @Transactional
    public void deleteHouse(Long id, Long schoolId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        StudentHouse house = houseRepository.findByIdAndSchoolId(id, effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("House not found"));
        houseRepository.delete(house);
    }

    public List<StudentResponse> getStudentsByHouse(Long houseId, Long schoolId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        StudentHouse house = houseRepository.findByIdAndSchoolId(houseId, effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("House not found"));
        
        return studentRepository.findBySchoolIdAndHouseId(effectiveSchoolId, houseId).stream()
                .map(this::toStudentResponse)
                .toList();
    }

    private StudentResponse toStudentResponse(Student student) {
        return new StudentResponse(
                student.getId(),
                student.getUserId(),
                student.getName(),
                student.getAdmissionNo(),
                student.getRollNumber(),
                student.getStatus(),
                student.getAdmissionDate(),
                student.getSchool().getId(),
                student.getSchoolClass() != null ? student.getSchoolClass().getId() : null,
                student.getSchoolClass() != null ? student.getSchoolClass().getName() : null,
                student.getSectionId(),
                student.getAcademicYearId(),
                student.getFirstName(),
                student.getLastName(),
                student.getGender(),
                student.getDateOfBirth(),
                student.getBloodGroup(),
                student.getReligion(),
                student.getNationality(),
                student.getPreviousSchool(),
                student.getAddress(),
                student.getPhotoUrl(),
                student.getGuardianName(),
                student.getGuardianRelation(),
                student.getGuardianPhone(),
                student.getGuardianEmail(),
                student.getGuardianOccupation(),
                student.getCategory() != null ? student.getCategory().getId() : null,
                student.getHouse() != null ? student.getHouse().getId() : null,
                student.getFamily() != null ? student.getFamily().getId() : null
        );
    }

    private StudentHouseResponse toResponse(StudentHouse house) {
        long totalStudents = studentRepository.countByHouseId(house.getId());
        long boysCount = studentRepository.countByHouseIdAndGender(house.getId(), "MALE");
        long girlsCount = studentRepository.countByHouseIdAndGender(house.getId(), "FEMALE");
        return toResponse(house, totalStudents, boysCount, girlsCount);
    }

    private StudentHouseResponse toResponse(StudentHouse house, long totalStudents, long boysCount, long girlsCount) {
        return new StudentHouseResponse(
                house.getId(),
                house.getSchool().getId(),
                house.getName(),
                house.getColorCode(),
                house.getDescription(),
                totalStudents,
                boysCount,
                girlsCount,
                "ACTIVE"
        );
    }
}
