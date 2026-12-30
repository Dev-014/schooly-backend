package com.school.erp.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.school.erp.api.ApiResponse;
import com.school.erp.exception.UnauthorizedException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.stream.Collectors;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final long STATUS_CACHE_TTL_MS = 60_000L;
    private static final int MAX_STATUS_CACHE_ENTRIES = 5_000;
    private record CachedFlag(boolean value, long expiresAt) {}
    private static final java.util.concurrent.ConcurrentHashMap<Long, CachedFlag> USER_ACTIVE_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.concurrent.ConcurrentHashMap<Long, CachedFlag> SCHOOL_SUSPENDED_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();

    public static void invalidateUserCache(Long userId) {
        if (userId != null) USER_ACTIVE_CACHE.remove(userId);
    }

    public static void invalidateSchoolCache(Long schoolId) {
        if (schoolId != null) SCHOOL_SUSPENDED_CACHE.remove(schoolId);
    }

    public static void clearStatusCaches() {
        USER_ACTIVE_CACHE.clear();
        SCHOOL_SUSPENDED_CACHE.clear();
    }

    private final JwtUtil jwtUtil;
    private final ObjectMapper objectMapper;
    private final org.springframework.beans.factory.ObjectProvider<com.school.erp.service.superadmin.SchoolService> schoolServiceProvider;
    private final org.springframework.beans.factory.ObjectProvider<com.school.erp.repository.auth.UserRepository> userRepositoryProvider;

    public JwtAuthenticationFilter(
            JwtUtil jwtUtil,
            ObjectMapper objectMapper,
            org.springframework.beans.factory.ObjectProvider<com.school.erp.service.superadmin.SchoolService> schoolServiceProvider,
            org.springframework.beans.factory.ObjectProvider<com.school.erp.repository.auth.UserRepository> userRepositoryProvider
    ) {
        this.jwtUtil = jwtUtil;
        this.objectMapper = objectMapper;
        this.schoolServiceProvider = schoolServiceProvider;
        this.userRepositoryProvider = userRepositoryProvider;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String uri = request.getRequestURI();
        String servletPath = request.getServletPath();
        String method = request.getMethod();
        if ("OPTIONS".equalsIgnoreCase(method) || isPublicPath(uri, method) || isPublicPath(servletPath, method)) {
            filterChain.doFilter(request, response);
            return;
        }

        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        try {
            if (header == null || header.isBlank()) {
                throw new UnauthorizedException("Missing Authorization header");
            }

            if (!header.startsWith("Bearer ")) {
                throw new UnauthorizedException("Invalid Authorization header");
            }

            String token = header.substring(7);
            AuthenticatedUser authenticatedUser = jwtUtil.parseAccessToken(token);

            long now = System.currentTimeMillis();
            if (authenticatedUser.userId() != null) {
                com.school.erp.repository.auth.UserRepository userRepo = userRepositoryProvider.getIfAvailable();
                if (userRepo != null) {
                    Long uid = authenticatedUser.userId();
                    CachedFlag cachedUser = USER_ACTIVE_CACHE.get(uid);
                    boolean isActive;
                    if (cachedUser != null && cachedUser.expiresAt() > now) {
                        isActive = cachedUser.value();
                    } else {
                        var userOpt = userRepo.findById(uid);
                        isActive = userOpt.isEmpty()
                                || userOpt.get().getStatus() == null
                                || "ACTIVE".equalsIgnoreCase(userOpt.get().getStatus());
                        if (USER_ACTIVE_CACHE.size() > MAX_STATUS_CACHE_ENTRIES) {
                            USER_ACTIVE_CACHE.clear();
                        }
                        USER_ACTIVE_CACHE.put(uid, new CachedFlag(isActive, now + STATUS_CACHE_TTL_MS));
                    }
                    if (!isActive) {
                        throw new UnauthorizedException("User account is inactive");
                    }
                }
            }

            if (authenticatedUser.schoolId() != null) {
                com.school.erp.service.superadmin.SchoolService schoolService = schoolServiceProvider.getIfAvailable();
                if (schoolService != null) {
                    Long sid = authenticatedUser.schoolId();
                    CachedFlag cachedSchool = SCHOOL_SUSPENDED_CACHE.get(sid);
                    boolean isSuspended;
                    if (cachedSchool != null && cachedSchool.expiresAt() > now) {
                        isSuspended = cachedSchool.value();
                    } else {
                        isSuspended = schoolService.isSchoolSuspended(sid);
                        if (SCHOOL_SUSPENDED_CACHE.size() > MAX_STATUS_CACHE_ENTRIES) {
                            SCHOOL_SUSPENDED_CACHE.clear();
                        }
                        SCHOOL_SUSPENDED_CACHE.put(sid, new CachedFlag(isSuspended, now + STATUS_CACHE_TTL_MS));
                    }
                    if (isSuspended) {
                        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                        objectMapper.writeValue(response.getWriter(), ApiResponse.error("SCHOOL_SUSPENDED"));
                        return;
                    }
                }
            }

            AuthContextHolder.set(authenticatedUser);

            List<SimpleGrantedAuthority> authorities = authenticatedUser.role() != null
                    ? List.of(new SimpleGrantedAuthority("ROLE_" + authenticatedUser.role().name()))
                    : List.of();
            UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                    authenticatedUser, null, authorities);
            SecurityContextHolder.getContext().setAuthentication(authentication);

            filterChain.doFilter(request, response);
        } catch (UnauthorizedException | IllegalArgumentException exception) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            objectMapper.writeValue(response.getWriter(), ApiResponse.error("Invalid or expired token"));
        } finally {
            AuthContextHolder.clear();
            SecurityContextHolder.clearContext();
        }
    }

    private boolean isPublicPath(String requestUri, String method) {
        if (requestUri == null) {
            return false;
        }
        // /auth/me, /auth/logout, and /auth/stop-impersonation require authentication — they are NOT public
        if (requestUri.equals("/auth/me") || requestUri.equals("/auth/logout") || requestUri.equals("/auth/stop-impersonation") ||
            requestUri.equals("/api/auth/me") || requestUri.equals("/api/auth/logout") || requestUri.equals("/api/auth/stop-impersonation") ||
            requestUri.equals("/api/v1/auth/me") || requestUri.equals("/api/v1/auth/logout") || requestUri.equals("/api/v1/auth/stop-impersonation")) {
            return false;
        }

        // Public access for Front CMS GET endpoints (Website pages, banners, galleries, notices, settings, menus).
        // Mutations (POST/PUT/DELETE) always require authentication and permission checks.
        if (requestUri.startsWith("/api/v1/cms") || requestUri.startsWith("/api/cms")) {
            return "GET".equalsIgnoreCase(method);
        }

        // Public website contact inquiry submission (dm-tech.in/contact)
        if ("POST".equalsIgnoreCase(method) &&
            (requestUri.equals("/api/v1/public/inquiries") || requestUri.equals("/api/public/inquiries"))) {
            return true;
        }

        // Mock S3 presigned upload & download endpoints emulate AWS S3 presigned URLs without Bearer header
        if (requestUri.startsWith("/api/v1/files/mock-s3-upload") || requestUri.startsWith("/api/v1/files/mock-s3-download")) {
            return true;
        }

        return requestUri.equals("/health") ||
               requestUri.startsWith("/auth/") ||
               requestUri.startsWith("/api/auth/") ||
               requestUri.startsWith("/api/v1/auth/") ||
               requestUri.startsWith("/onboarding") ||
               requestUri.startsWith("/api/onboarding") ||
               requestUri.startsWith("/api/v1/onboarding") ||
               requestUri.startsWith("/swagger-ui") ||
               requestUri.equals("/swagger-ui.html") ||
               requestUri.startsWith("/v3/api-docs") ||
               requestUri.startsWith("/webjars") ||
               requestUri.equals("/error") ||
               requestUri.equals("/");
    }
}
