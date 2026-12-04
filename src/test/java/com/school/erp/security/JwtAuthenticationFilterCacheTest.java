package com.school.erp.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.school.erp.entity.auth.User;
import com.school.erp.entity.auth.UserRole;
import com.school.erp.repository.auth.UserRepository;
import com.school.erp.service.superadmin.SchoolService;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

class JwtAuthenticationFilterCacheTest {

    private JwtUtil jwtUtil;
    private UserRepository userRepository;
    private SchoolService schoolService;
    private JwtAuthenticationFilter filter;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        JwtAuthenticationFilter.clearStatusCaches();
        ObjectMapper mapper = new ObjectMapper();
        jwtUtil = new JwtUtil("test-secret-key-at-least-32-characters-long!!", 60_000L, 120_000L, mapper);
        userRepository = mock(UserRepository.class);
        schoolService = mock(SchoolService.class);

        ObjectProvider<SchoolService> schoolProvider = mock(ObjectProvider.class);
        when(schoolProvider.getIfAvailable()).thenReturn(schoolService);

        ObjectProvider<UserRepository> userProvider = mock(ObjectProvider.class);
        when(userProvider.getIfAvailable()).thenReturn(userRepository);

        filter = new JwtAuthenticationFilter(jwtUtil, mapper, schoolProvider, userProvider);
    }

    @Test
    void cachesUserAndSchoolStatusAcrossBurstRequests_andHonorsInvalidation() throws Exception {
        String token = jwtUtil.generateAccessToken(42L, 1000L, UserRole.ADMIN);

        User activeUser = new User();
        activeUser.setId(42L);
        activeUser.setStatus("ACTIVE");
        when(userRepository.findById(42L)).thenReturn(Optional.of(activeUser));
        when(schoolService.isSchoolSuspended(1000L)).thenReturn(false);

        FilterChain chain = mock(FilterChain.class);

        // Simulate 14 concurrent/burst dashboard requests
        for (int i = 0; i < 14; i++) {
            MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/dashboard/overview");
            req.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token);
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(req, res, chain);
            assertEquals(200, res.getStatus());
        }

        // Only 1 DB query each instead of 14!
        verify(userRepository, times(1)).findById(42L);
        verify(schoolService, times(1)).isSchoolSuspended(1000L);
        verify(chain, times(14)).doFilter(any(), any());

        // Now suspend school and invalidate cache -> next request immediately blocks with 403
        when(schoolService.isSchoolSuspended(1000L)).thenReturn(true);
        JwtAuthenticationFilter.invalidateSchoolCache(1000L);

        MockHttpServletRequest reqAfterSuspend = new MockHttpServletRequest("GET", "/api/dashboard/overview");
        reqAfterSuspend.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        MockHttpServletResponse resAfterSuspend = new MockHttpServletResponse();
        filter.doFilter(reqAfterSuspend, resAfterSuspend, chain);

        assertEquals(403, resAfterSuspend.getStatus());
        verify(schoolService, times(2)).isSchoolSuspended(1000L);
    }
}
