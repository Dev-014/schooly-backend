package com.school.erp.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.school.erp.dto.cms.*;
import com.school.erp.entity.auth.UserRole;
import com.school.erp.entity.cms.*;
import com.school.erp.entity.superadmin.School;
import com.school.erp.exception.ForbiddenException;
import com.school.erp.exception.ResourceNotFoundException;
import com.school.erp.repository.cms.*;
import com.school.erp.repository.superadmin.SchoolRepository;
import com.school.erp.security.AuthContextHolder;
import com.school.erp.security.AuthenticatedUser;
import com.school.erp.service.cms.CmsService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CmsServiceSyncTest {
    @Mock CmsEventRepository eventRepository;
    @Mock CmsGalleryRepository galleryRepository;
    @Mock CmsNoticeRepository noticeRepository;
    @Mock CmsPageRepository pageRepository;
    @Mock CmsMenuGroupRepository menuGroupRepository;
    @Mock CmsMenuItemRepository menuItemRepository;
    @Mock CmsBannerRepository bannerRepository;
    @Mock CmsMediaRepository mediaRepository;
    @Mock CmsTestimonialRepository testimonialRepository;
    @Mock CmsSettingRepository settingRepository;
    @Mock SchoolRepository schoolRepository;
    @Spy ObjectMapper objectMapper = new ObjectMapper();
    @Mock com.school.erp.service.cms.NoticeBoardSseService noticeBoardSseService;
    @InjectMocks CmsService service;

    @AfterEach
    void tearDown() {
        AuthContextHolder.clear();
    }

    @Test
    void galleryCaptionsAndLegacyUrlsSurviveReload() {
        when(galleryRepository.save(any())).thenAnswer(call -> {
            CmsGallery entity = call.getArgument(0);
            entity.setId(12L);
            when(galleryRepository.findById(12L)).thenReturn(Optional.of(entity));
            return entity;
        });
        var created = service.createGallery(CmsGalleryDto.builder().schoolId(7L).title("Sports")
                .photos(List.of(new CmsGalleryPhotoDto(null, "data:image/png;base64,abc", "Relay final")))
                .seoTitle("Sports day").build());
        assertEquals(List.of("data:image/png;base64,abc"), created.getGalleryImages());
        var reloaded = service.getGalleryById(12L);
        assertEquals("Relay final", reloaded.getPhotos().get(0).getCaption());
        assertNotNull(reloaded.getPhotos().get(0).getId());
        assertEquals("Sports day", reloaded.getSeoTitle());
        assertEquals(7L, reloaded.getSchoolId());
    }

    @Test
    void legacyAlbumsReadAsPhotosAndCanClearPhotos() {
        var entity = CmsGallery.builder().id(12L).title("Legacy").galleryImages("[\"https://school.test/a.jpg\"]").build();
        when(galleryRepository.findById(12L)).thenReturn(Optional.of(entity));
        when(galleryRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        assertEquals("https://school.test/a.jpg", service.getGalleryById(12L).getPhotos().get(0).getUrl());
        var saved = service.updateGallery(12L, CmsGalleryDto.builder().title("Legacy").photos(List.of()).build());
        assertTrue(saved.getPhotos().isEmpty());
        assertTrue(saved.getGalleryImages().isEmpty());
    }

    @Test
    void bannerTargetLinkPersistsInEntityAndResponse() {
        when(bannerRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        var response = service.createBanner(CmsBannerDto.builder().schoolId(7L).fileName("Admissions")
                .url("data:image/png;base64,abc").targetLink("/site/pages/admissions").build());
        assertEquals("/site/pages/admissions", response.getTargetLink());
        assertEquals(7L, response.getSchoolId());
    }

    @Test
    void blankSearchUsesIndexedSchoolQueriesAndNeverPassesNullToLikeQueries() {
        when(eventRepository.findBySchoolIdOrderByIdDesc(7L)).thenReturn(List.of());
        when(galleryRepository.findBySchoolIdOrderByIdDesc(7L)).thenReturn(List.of());
        when(noticeRepository.findBySchoolIdOrderByIdDesc(7L)).thenReturn(List.of());
        when(pageRepository.findBySchoolIdOrderByIdDesc(7L)).thenReturn(List.of());
        when(menuGroupRepository.findBySchoolIdOrderByIdAsc(7L)).thenReturn(List.of());
        when(bannerRepository.findBySchoolIdOrderByIdDesc(7L)).thenReturn(List.of());
        when(mediaRepository.findBySchoolIdOrderByIdDesc(7L)).thenReturn(List.of());
        when(testimonialRepository.findBySchoolIdOrderByIdDesc(7L)).thenReturn(List.of());

        service.getAllEvents(7L, null);
        service.getAllEvents(7L, "   ");
        service.getAllGalleries(7L, null);
        service.getAllNotices(7L, "");
        service.getAllPages(7L, null);
        service.getAllMenus(7L, "");
        service.getAllBanners(7L, null, "all");
        service.getAllMedia(7L, " ", "Select");
        service.getAllTestimonials(7L, null);

        verify(eventRepository, never()).searchEvents(any(), any());
        verify(galleryRepository, never()).searchGalleries(any(), any());
        verify(noticeRepository, never()).searchNotices(any(), any());
        verify(pageRepository, never()).searchPages(any(), any());
        verify(menuGroupRepository, never()).searchMenuGroups(any(), any());
        verify(bannerRepository, never()).searchBanners(any(), any(), any());
        verify(mediaRepository, never()).searchMedia(any(), any(), any());
        verify(testimonialRepository, never()).searchTestimonials(any(), any());
    }

    @Test
    void nonBlankSearchTrimsQueryAndResolvesSchoolIdFromAuthContext() {
        AuthContextHolder.set(new AuthenticatedUser(99L, 7L, UserRole.ADMIN));
        when(noticeRepository.searchNotices(7L, "Olympiad")).thenReturn(List.of());
        when(mediaRepository.findBySchoolIdAndFileTypeIgnoreCaseOrderByIdDesc(7L, "image")).thenReturn(List.of());

        service.getAllNotices(null, "  Olympiad ");
        service.getAllMedia(null, "", "image");

        verify(noticeRepository).searchNotices(7L, "Olympiad");
        verify(mediaRepository).findBySchoolIdAndFileTypeIgnoreCaseOrderByIdDesc(7L, "image");
    }

    @Test
    void settingsFallbackUsesGlobalTemplateRatherThanAnotherSchoolRow() {
        when(settingRepository.findFirstBySchoolIdOrderByIdAsc(7L)).thenReturn(Optional.empty());
        when(settingRepository.findFirstBySchoolIdIsNullOrderByIdAsc())
                .thenReturn(Optional.of(CmsSetting.builder().id(1L).schoolId(null).contactEmail("template@school.test").build()));

        CmsSettingDto settings = service.getSettings(7L);

        assertEquals(7L, settings.getSchoolId());
        assertEquals("template@school.test", settings.getContactEmail());
        verify(settingRepository, never()).findFirstByOrderByIdAsc();
    }

    @Test
    void resolvePublicSchoolBySlugChecksSubdomainThenCode() {
        School bySubdomain = new School();
        bySubdomain.setId(11L);
        bySubdomain.setName("Emerald Heights");
        bySubdomain.setCode("EHWS");
        bySubdomain.setSubdomain("ehws");
        when(schoolRepository.findBySubdomainIgnoreCase("ehws")).thenReturn(Optional.of(bySubdomain));

        var resolved = service.resolvePublicSchoolBySlug("  ehws ");
        assertEquals(11L, resolved.getId());
        assertEquals("ehws", resolved.getSlug());

        when(schoolRepository.findBySubdomainIgnoreCase("dps")).thenReturn(Optional.empty());
        School byCode = new School();
        byCode.setId(12L);
        byCode.setName("DPS Indore");
        byCode.setCode("DPS");
        when(schoolRepository.findByCodeIgnoreCase("dps")).thenReturn(Optional.of(byCode));

        var resolvedByCode = service.resolvePublicSchoolBySlug("dps");
        assertEquals(12L, resolvedByCode.getId());
        assertEquals("dps", resolvedByCode.getSlug());

        when(schoolRepository.findBySubdomainIgnoreCase("unknown")).thenReturn(Optional.empty());
        when(schoolRepository.findByCodeIgnoreCase("unknown")).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> service.resolvePublicSchoolBySlug("unknown"));
    }

    @Test
    void updateSettingsValidatesSupportedThemesAndEnforcesSchoolScope() {
        AuthContextHolder.set(new AuthenticatedUser(99L, 7L, UserRole.ADMIN));
        assertThrows(ForbiddenException.class, () ->
                service.updateSettings(8L, CmsSettingDto.builder().activeThemeId(2).build()));

        assertThrows(IllegalArgumentException.class, () ->
                service.updateSettings(7L, CmsSettingDto.builder().activeThemeId(99).build()));

        when(settingRepository.findFirstBySchoolIdOrderByIdAsc(7L)).thenReturn(Optional.empty());
        when(settingRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        CmsSettingDto saved = service.updateSettings(7L, CmsSettingDto.builder().activeThemeId(2).build());
        assertEquals(7L, saved.getSchoolId());
        assertEquals(2, saved.getActiveThemeId());
    }

    @Test
    void emptyHeaderAutoSeedsDefaultItemsAndEnforcesMaxTopLevelLimit() {
        CmsMenuGroup emptyHeader = CmsMenuGroup.builder().id(50L).schoolId(7L).title("Header").build();
        when(menuGroupRepository.findBySchoolIdOrderByIdAsc(7L)).thenReturn(List.of(emptyHeader));
        when(menuItemRepository.findByMenuGroupIdOrderBySortOrderAscIdAsc(50L))
                .thenReturn(List.of())
                .thenReturn(List.of(
                        CmsMenuItem.builder().id(1L).menuGroupId(50L).title("Home").url("/").build(),
                        CmsMenuItem.builder().id(2L).menuGroupId(50L).title("About").url("#about").build()
                ));

        var groups = service.getAllMenus(7L, null);
        verify(menuItemRepository).saveAll(argThat((Iterable<CmsMenuItem> items) -> {
            int count = 0;
            for (CmsMenuItem ignored : items) count++;
            return count == 6;
        }));
        assertEquals(1, groups.size());
        assertEquals(2, groups.get(0).getItems().size());

        when(menuGroupRepository.findById(50L)).thenReturn(Optional.of(emptyHeader));
        List<CmsMenuItem> sevenTopLevel = List.of(
                CmsMenuItem.builder().id(1L).build(), CmsMenuItem.builder().id(2L).build(),
                CmsMenuItem.builder().id(3L).build(), CmsMenuItem.builder().id(4L).build(),
                CmsMenuItem.builder().id(5L).build(), CmsMenuItem.builder().id(6L).build(),
                CmsMenuItem.builder().id(7L).build()
        );
        when(menuItemRepository.findByMenuGroupIdOrderBySortOrderAscIdAsc(50L)).thenReturn(sevenTopLevel);
        assertThrows(IllegalArgumentException.class, () ->
                service.addMenuItem(50L, CmsMenuDto.MenuItemDto.builder().title("Eighth").url("/8").build()));

        when(menuItemRepository.existsById(1L)).thenReturn(true);
        service.deleteMenuItem(1L);
        verify(menuItemRepository).deleteById(1L);
        verify(menuGroupRepository, never()).deleteById(any());
    }
}
