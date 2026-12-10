package com.school.erp.dto.certificate;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class IdCardConfigurationDTO {
    private Long schoolId;
    private String studentConfigJson;
    private String staffConfigJson;
}
