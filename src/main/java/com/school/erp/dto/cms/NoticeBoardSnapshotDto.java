package com.school.erp.dto.cms;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class NoticeBoardSnapshotDto {

    private Long schoolId;
    private String schoolName;
    private String websiteLogo;
    private String description;
    private String code;
    private Integer activeThemeId;
    private Boolean enabled;
    private String schoolTourVideoUrl;
    private String updatedAt;
    private List<CmsNoticeDto> notices;
    private List<CmsEventDto> events;
    private List<CmsBannerDto> banners;
    private List<CmsMediaDto> videos;
}
