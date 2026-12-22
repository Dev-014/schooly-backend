package com.school.erp.service.cms;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.school.erp.dto.cms.NoticeBoardConfigDto;
import com.school.erp.dto.cms.NoticeBoardSnapshotDto;
import com.school.erp.entity.cms.CmsBanner;
import com.school.erp.entity.cms.CmsEvent;
import com.school.erp.entity.cms.CmsMedia;
import com.school.erp.entity.cms.CmsNotice;
import com.school.erp.entity.cms.CmsSetting;
import com.school.erp.entity.superadmin.School;
import com.school.erp.exception.ForbiddenException;
import com.school.erp.exception.ResourceNotFoundException;
import com.school.erp.repository.cms.*;
import com.school.erp.repository.superadmin.SchoolRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class NoticeBoardServiceAndSseTest {

    @Mock private CmsEventRepository eventRepository;
    @Mock private CmsGalleryRepository galleryRepository;
    @Mock private CmsNoticeRepository noticeRepository;
    @Mock private CmsPageRepository pageRepository;
    @Mock private CmsMenuGroupRepository menuGroupRepository;
    @Mock private CmsMenuItemRepository menuItemRepository;
    @Mock private CmsBannerRepository bannerRepository;
    @Mock private CmsMediaRepository mediaRepository;
    @Mock private CmsTestimonialRepository testimonialRepository;
    @Mock private CmsSettingRepository settingRepository;
    @Mock private SchoolRepository schoolRepository;
    @Spy private ObjectMapper objectMapper = new ObjectMapper();
    @Spy private NoticeBoardSseService noticeBoardSseService = new NoticeBoardSseService();

    @InjectMocks private CmsService cmsService;

    @Test
    void getNoticeBoardConfig_GeneratesAndPersistsCodeWhenMissing() {
        CmsSetting setting = CmsSetting.builder().id(1L).schoolId(1000L).build();
        when(settingRepository.findFirstBySchoolIdOrderByIdAsc(1000L)).thenReturn(Optional.of(setting));
        when(settingRepository.findFirstByNoticeBoardCode(any())).thenReturn(Optional.empty());
        when(settingRepository.save(any(CmsSetting.class))).thenAnswer(inv -> inv.getArgument(0));
        School school = new School();
        school.setId(1000L);
        school.setName("Man Mandir");
        when(schoolRepository.findById(1000L)).thenReturn(Optional.of(school));

        NoticeBoardConfigDto config = cmsService.getNoticeBoardConfig(1000L);

        assertNotNull(config.getCode());
        assertTrue(config.getCode().length() >= 30);
        assertEquals(6, config.getActiveThemeId());
        assertTrue(config.getEnabled());
        assertEquals("Man Mandir", config.getSchoolName());
        verify(settingRepository).save(any(CmsSetting.class));
    }

    @Test
    void getPublicNoticeBoardSnapshot_ReturnsAggregatedPayloadWithVideosAndBanners() {
        CmsSetting setting = CmsSetting.builder()
                .id(1L)
                .schoolId(1000L)
                .noticeBoardCode("VALID_CODE_123456")
                .noticeBoardThemeId(3)
                .noticeBoardEnabled(true)
                .schoolTourVideoUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
                .metaDescription("Welcome campus")
                .build();
        when(settingRepository.findFirstByNoticeBoardCode("VALID_CODE_123456")).thenReturn(Optional.of(setting));
        School school = new School();
        school.setId(1000L);
        school.setName("Man Mandir");
        when(schoolRepository.findById(1000L)).thenReturn(Optional.of(school));
        when(noticeRepository.findBySchoolIdOrderByIdDesc(1000L)).thenReturn(List.of(
                CmsNotice.builder().id(10L).schoolId(1000L).title("Annual Day").date("2026-12-25").build()
        ));
        when(eventRepository.findBySchoolIdOrderByIdDesc(1000L)).thenReturn(List.of(
                CmsEvent.builder().id(20L).schoolId(1000L).title("Sports Meet").startDate("2027-01-10").venue("Ground").build()
        ));
        when(bannerRepository.findBySchoolIdOrderByIdDesc(1000L)).thenReturn(List.of(
                CmsBanner.builder().id(30L).schoolId(1000L).fileName("Campus").url("https://img.example/1.jpg").fileType("image").build()
        ));
        when(mediaRepository.findBySchoolIdOrderByIdDesc(1000L)).thenReturn(List.of(
                CmsMedia.builder().id(40L).schoolId(1000L).fileName("Tour").fileType("youtube").youtubeUrl("https://youtu.be/abc123").build(),
                CmsMedia.builder().id(41L).schoolId(1000L).fileName("Brochure").fileType("document").url("https://doc.example/a.pdf").build()
        ));

        NoticeBoardSnapshotDto snapshot = cmsService.getPublicNoticeBoardSnapshot("VALID_CODE_123456");

        assertEquals("Man Mandir", snapshot.getSchoolName());
        assertEquals(3, snapshot.getActiveThemeId());
        assertEquals(1, snapshot.getNotices().size());
        assertEquals(1, snapshot.getEvents().size());
        assertEquals(1, snapshot.getBanners().size());
        assertEquals(1, snapshot.getVideos().size());
        assertEquals("Tour", snapshot.getVideos().get(0).getFileName());
    }

    @Test
    void getPublicNoticeBoardSnapshot_ThrowsWhenDisabledOrInvalid() {
        when(settingRepository.findFirstByNoticeBoardCode("DISABLED_CODE")).thenReturn(Optional.of(
                CmsSetting.builder().id(1L).schoolId(1000L).noticeBoardCode("DISABLED_CODE").noticeBoardEnabled(false).build()
        ));
        when(settingRepository.findFirstByNoticeBoardCode("MISSING")).thenReturn(Optional.empty());

        assertThrows(ForbiddenException.class, () -> cmsService.getPublicNoticeBoardSnapshot("DISABLED_CODE"));
        assertThrows(ResourceNotFoundException.class, () -> cmsService.getPublicNoticeBoardSnapshot("MISSING"));
    }

    @Test
    void noticeBoardSseService_SubscribesAndBroadcastsWithoutError() {
        SseEmitter emitter = noticeBoardSseService.subscribe(1000L);
        assertNotNull(emitter);
        assertDoesNotThrow(() -> noticeBoardSseService.broadcast(1000L, "notice_created"));
        assertDoesNotThrow(() -> noticeBoardSseService.sendHeartbeat());
    }
}
