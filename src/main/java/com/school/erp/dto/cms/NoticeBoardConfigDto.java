package com.school.erp.dto.cms;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class NoticeBoardConfigDto {

    @Size(min = 8, max = 64, message = "Display code must be between 8 and 64 characters")
    private String code;

    @Min(value = 1, message = "Theme ID must be between 1 and 6")
    @Max(value = 6, message = "Theme ID must be between 1 and 6")
    @Builder.Default
    private Integer activeThemeId = 6;

    @Builder.Default
    private Boolean enabled = true;

    private Long schoolId;
    private String schoolName;
}
