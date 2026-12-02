package com.school.erp.entity.hr;

import com.school.erp.entity.superadmin.School;
import com.school.erp.entity.hr.Staff;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import java.time.LocalDate;
import java.time.LocalTime;
import java.math.BigDecimal;

@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "staff_attendance")
public class StaffAttendance {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "school_id", nullable = false)
    private School school;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "staff_id", nullable = false)
    private Staff staff;

    @Column(name = "attendance_date", nullable = false)
    private LocalDate attendanceDate;

    @Column(name = "status", nullable = false)
    private String status;

    @Column(name = "check_in_time")
    private LocalTime checkInTime;

    @Column(name = "check_out_time")
    private LocalTime checkOutTime;

    @Column(name = "working_hours")
    private BigDecimal workingHours;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    @Column(name = "is_correction_requested")
    private Boolean isCorrectionRequested = false;

    @Column(name = "correction_status")
    private String correctionStatus;

    @Column(name = "latitude")
    private Double latitude;

    @Column(name = "longitude")
    private Double longitude;

    @Column(name = "marked_via")
    private String markedVia = "WEB";

    @Column(name = "location_address")
    private String locationAddress;

    @Column(name = "distance_meters")
    private Double distanceMeters;
}
