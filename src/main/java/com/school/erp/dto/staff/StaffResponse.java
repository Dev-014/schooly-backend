package com.school.erp.dto.staff;

import java.math.BigDecimal;
import java.time.LocalDate;

public record StaffResponse(
        Long id,
        Long userId,
        Long schoolId,
        Long departmentId,
        Long designationId,
        LocalDate joiningDate,
        BigDecimal salary,
        String status,
        String firstName,
        String lastName,
        String department,
        String designation,
        String photoUrl,
        String phone,
        String email,
        String assignedClassAndSection,
        String generatedPassword,
        java.util.List<String> roles,
        String staffCode,
        String biometricId,
        LocalDate dateOfBirth,
        String gender,
        String maritalStatus,
        String fatherName,
        String motherName,
        String emergencyContact,
        String currentAddress,
        String permanentAddress,
        String qualification,
        String workExperience,
        String contractType,
        String workShift,
        String location,
        String notes,
        Long reportingManagerId,
        String reportingManagerName
) {
}
