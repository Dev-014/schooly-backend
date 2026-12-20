package com.school.erp.controller.student;

import com.school.erp.api.ApiResponse;
import com.school.erp.dto.student.StudentLeaveRequest;
import com.school.erp.dto.student.StudentLeaveResponse;
import com.school.erp.security.PermissionRequired;
import com.school.erp.service.student.StudentLeaveService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;
import java.time.LocalDate;

@RestController
@RequestMapping("/api/student-leaves")
public class StudentLeaveController {

    private final StudentLeaveService leaveService;

    public StudentLeaveController(StudentLeaveService leaveService) {
        this.leaveService = leaveService;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<StudentLeaveResponse>>> getAllLeaves(
            @RequestParam(required = false) Long schoolId,
            @RequestParam(required = false) Long studentId,
            @RequestParam(required = false) Long classId,
            @RequestParam(required = false) Long sectionId,
            @RequestParam(required = false) LocalDate startDate,
            @RequestParam(required = false) LocalDate endDate
    ) {
        var leaves = classId == null && sectionId == null && startDate == null && endDate == null
                ? leaveService.getAllLeaves(schoolId, studentId)
                : leaveService.getAllLeaves(schoolId, studentId, classId, sectionId, startDate, endDate);
        return ResponseEntity.ok(ApiResponse.success(leaves, "Student leaves retrieved successfully"));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<StudentLeaveResponse>> createLeave(
            @Valid @RequestBody StudentLeaveRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(leaveService.createLeave(request), "Student leave created successfully"));
    }

    @PutMapping("/{id}")
    @PermissionRequired("leave_management.student_leaves.edit")
    public ResponseEntity<ApiResponse<StudentLeaveResponse>> updateLeave(
            @PathVariable Long id,
            @Valid @RequestBody StudentLeaveRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.success(leaveService.updateLeave(id, request), "Student leave updated successfully"));
    }

    public record ReplaceAttachmentRequest(UUID previousFileId, @NotNull UUID fileId) {}

    @PatchMapping("/{id}/attachment")
    @PermissionRequired("leave_management.student_leaves.edit")
    public ResponseEntity<ApiResponse<StudentLeaveResponse>> replaceAttachment(
            @PathVariable Long id,
            @RequestParam(required = false) Long schoolId,
            @Valid @RequestBody ReplaceAttachmentRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                leaveService.replaceAttachment(id, schoolId, request.previousFileId(), request.fileId()),
                "Leave attachment replaced"
        ));
    }

    @DeleteMapping("/{id}")
    @PermissionRequired({"leave_management.student_leaves.edit", "leave_management.student_leaves.view"})
    public ResponseEntity<ApiResponse<Void>> deleteLeave(
            @PathVariable Long id,
            @RequestParam(required = false) Long schoolId
    ) {
        leaveService.deleteLeave(id, schoolId);
        return ResponseEntity.ok(ApiResponse.success(null, "Student leave deleted successfully"));
    }
}
