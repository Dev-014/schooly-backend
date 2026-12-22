package com.school.erp.controller.admin.exam;

import com.school.erp.api.ApiResponse;
import com.school.erp.dto.exam.ExamTypeRequest;
import com.school.erp.dto.exam.ExamTypeResponse;
import com.school.erp.security.PermissionRequired;
import com.school.erp.service.exam.ExamTypeService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping({"/api/v1/admin/exams/types", "/api/v1/exams/types"})
@RequiredArgsConstructor
public class AdminExamTypeController {

    private final ExamTypeService examTypeService;

    @GetMapping
    @PermissionRequired({
            "exams_results.exam_types.view",
            "exams_results.exam_setup_student.view",
            "exams_results.exam_setup_student.edit"
    })
    public ResponseEntity<ApiResponse<List<ExamTypeResponse>>> getExamTypes(
            @RequestParam(required = false) Long schoolId,
            @RequestParam(required = false) Boolean activeOnly) {
        return ResponseEntity.ok(ApiResponse.success(
                examTypeService.getExamTypes(schoolId, activeOnly),
                "Exam types retrieved successfully"));
    }

    @GetMapping("/{id}")
    @PermissionRequired("exams_results.exam_types.view")
    public ResponseEntity<ApiResponse<ExamTypeResponse>> getExamTypeById(
            @RequestParam(required = false) Long schoolId,
            @PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(
                examTypeService.getExamTypeById(schoolId, id),
                "Exam type details retrieved successfully"));
    }

    @PostMapping
    @PermissionRequired("exams_results.exam_types.edit")
    public ResponseEntity<ApiResponse<ExamTypeResponse>> createExamType(
            @RequestParam(required = false) Long schoolId,
            @Valid @RequestBody ExamTypeRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                examTypeService.createExamType(schoolId, request),
                "Exam type created successfully"));
    }

    @PutMapping("/{id}")
    @PermissionRequired("exams_results.exam_types.edit")
    public ResponseEntity<ApiResponse<ExamTypeResponse>> updateExamType(
            @RequestParam(required = false) Long schoolId,
            @PathVariable Long id,
            @Valid @RequestBody ExamTypeRequest request) {
        return ResponseEntity.ok(ApiResponse.success(
                examTypeService.updateExamType(schoolId, id, request),
                "Exam type updated successfully"));
    }

    @DeleteMapping("/{id}")
    @PermissionRequired("exams_results.exam_types.edit")
    public ResponseEntity<ApiResponse<Void>> deleteExamType(
            @RequestParam(required = false) Long schoolId,
            @PathVariable Long id) {
        examTypeService.deleteExamType(schoolId, id);
        return ResponseEntity.ok(ApiResponse.success(null, "Exam type deleted successfully"));
    }
}
