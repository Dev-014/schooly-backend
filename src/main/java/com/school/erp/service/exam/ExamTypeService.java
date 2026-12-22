package com.school.erp.service.exam;

import com.school.erp.dto.exam.ExamTypeRequest;
import com.school.erp.dto.exam.ExamTypeResponse;
import com.school.erp.entity.exam.ExamType;
import com.school.erp.entity.superadmin.School;
import com.school.erp.exception.BadRequestException;
import com.school.erp.exception.ResourceNotFoundException;
import com.school.erp.repository.exam.ExamTypeRepository;
import com.school.erp.repository.superadmin.SchoolRepository;
import com.school.erp.security.AuthContextService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ExamTypeService {

    private final AuthContextService authContextService;
    private final ExamTypeRepository examTypeRepository;
    private final SchoolRepository schoolRepository;

    @Transactional(readOnly = true)
    public List<ExamTypeResponse> getExamTypes(Long rawSchoolId, Boolean activeOnly) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);
        List<ExamType> list = Boolean.TRUE.equals(activeOnly)
                ? examTypeRepository.findBySchoolIdAndIsActiveTrueOrderByDisplayOrderAscNameAsc(schoolId)
                : examTypeRepository.findBySchoolIdOrderByDisplayOrderAscNameAsc(schoolId);
        return list.stream().map(this::mapToResponse).collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public ExamTypeResponse getExamTypeById(Long rawSchoolId, Long id) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);
        ExamType type = examTypeRepository.findByIdAndSchoolId(id, schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Exam type not found with id: " + id));
        return mapToResponse(type);
    }

    @Transactional
    public ExamTypeResponse createExamType(Long rawSchoolId, ExamTypeRequest request) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);
        String trimmedName = request.getName().trim();
        if (examTypeRepository.existsBySchoolIdAndNameIgnoreCase(schoolId, trimmedName)) {
            throw new BadRequestException("An exam type with name '" + trimmedName + "' already exists.");
        }
        School school = schoolRepository.findById(schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("School not found with id: " + schoolId));

        ExamType type = new ExamType();
        type.setSchool(school);
        type.setName(trimmedName);
        type.setDescription(request.getDescription() != null ? request.getDescription().trim() : null);
        type.setIsActive(request.getIsActive() != null ? request.getIsActive() : true);
        type.setDisplayOrder(request.getDisplayOrder() != null ? request.getDisplayOrder() : 1);

        return mapToResponse(examTypeRepository.save(type));
    }

    @Transactional
    public ExamTypeResponse updateExamType(Long rawSchoolId, Long id, ExamTypeRequest request) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);
        ExamType type = examTypeRepository.findByIdAndSchoolId(id, schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Exam type not found with id: " + id));

        String trimmedName = request.getName().trim();
        if (examTypeRepository.existsBySchoolIdAndNameIgnoreCaseAndIdNot(schoolId, trimmedName, id)) {
            throw new BadRequestException("An exam type with name '" + trimmedName + "' already exists.");
        }

        type.setName(trimmedName);
        type.setDescription(request.getDescription() != null ? request.getDescription().trim() : null);
        if (request.getIsActive() != null) {
            type.setIsActive(request.getIsActive());
        }
        if (request.getDisplayOrder() != null) {
            type.setDisplayOrder(request.getDisplayOrder());
        }

        return mapToResponse(examTypeRepository.save(type));
    }

    @Transactional
    public void deleteExamType(Long rawSchoolId, Long id) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);
        ExamType type = examTypeRepository.findByIdAndSchoolId(id, schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Exam type not found with id: " + id));
        examTypeRepository.delete(type);
    }

    private ExamTypeResponse mapToResponse(ExamType type) {
        return ExamTypeResponse.builder()
                .id(type.getId())
                .schoolId(type.getSchool() != null ? type.getSchool().getId() : null)
                .name(type.getName())
                .description(type.getDescription())
                .isActive(type.getIsActive())
                .displayOrder(type.getDisplayOrder())
                .createdAt(type.getCreatedAt())
                .updatedAt(type.getUpdatedAt())
                .build();
    }
}
