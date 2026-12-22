package com.school.erp.entity.hr;

import com.school.erp.entity.superadmin.School;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "school_holidays")
@Getter
@Setter
@NoArgsConstructor
public class SchoolHoliday {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "school_id", nullable = false)
    private School school;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    @Column(name = "holiday_date", nullable = false)
    private LocalDate holidayDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    @Column(name = "holiday_type", nullable = false, length = 40)
    private String holidayType = "SCHOOL";

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "is_paid", nullable = false)
    private Boolean isPaid = Boolean.TRUE;

    @Column(name = "status", nullable = false, length = 20)
    private String status = "ACTIVE";

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PrePersist
    public void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (this.createdAt == null) this.createdAt = now;
        this.updatedAt = now;
        if (this.isPaid == null) this.isPaid = Boolean.TRUE;
        if (this.status == null || this.status.isBlank()) this.status = "ACTIVE";
        if (this.holidayType == null || this.holidayType.isBlank()) this.holidayType = "SCHOOL";
    }

    @PreUpdate
    public void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }
}
