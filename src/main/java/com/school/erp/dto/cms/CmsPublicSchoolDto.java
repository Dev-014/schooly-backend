package com.school.erp.dto.cms;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CmsPublicSchoolDto {
    private Long id;
    private String name;
    private String code;
    private String subdomain;
    private String slug;
    private String logoUrl;
}
