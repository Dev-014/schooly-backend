package com.school.erp.dto.exam;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StudentExamAttendanceItemResponse {
    private Long id;
    private Long studentId;
    private Long termId;
    private String termName;
    private Long examSetupId;
    private String examName;
    private Long examScheduleId;
    private String subjectName;
    private String subjectCode;
    private LocalDate examDate;
    private LocalTime startTime;
    private LocalTime endTime;
    private String roomNumber;
    private String seatAssignment;
    private String attendanceStatus; // PRESENT, ABSENT, LEAVE
    private String remarks;
}
