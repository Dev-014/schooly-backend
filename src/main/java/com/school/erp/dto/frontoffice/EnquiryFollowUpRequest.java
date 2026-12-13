package com.school.erp.dto.frontoffice;

import com.fasterxml.jackson.annotation.JsonSetter;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EnquiryFollowUpRequest {

    @NotBlank(message = "Action type is required")
    private String actionType; // Inbound Call, Outbound Call, Document Upload, Campus Tour, Meeting, Email

    private String notes;

    private LocalDateTime followUpDate;

    @JsonSetter("followUpDate")
    public void setFollowUpDateFlexible(String raw) {
        if (raw == null || raw.isBlank()) {
            this.followUpDate = null;
            return;
        }
        String trimmed = raw.trim();
        if (trimmed.length() == 10) {
            this.followUpDate = LocalDate.parse(trimmed).atStartOfDay();
        } else if (trimmed.endsWith("Z") || trimmed.matches(".*[+-]\\d{2}:?\\d{2}$")) {
            this.followUpDate = OffsetDateTime.parse(trimmed).toLocalDateTime();
        } else {
            this.followUpDate = LocalDateTime.parse(trimmed);
        }
    }

    private Long recordedByStaffId;

    private LocalDate nextFollowUpDate;

    private String updatedStatus;
}
