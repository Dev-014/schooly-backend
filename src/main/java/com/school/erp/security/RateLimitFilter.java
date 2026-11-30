package com.school.erp.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.school.erp.api.ApiResponse;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * In-memory fixed-window rate limiter filter applied inside the Spring Security chain
 * (after CorsFilter) so 429 Too Many Requests responses always carry proper CORS headers
 * and a standard ApiResponse JSON body.
 */
@Component
@Slf4j
public class RateLimitFilter extends OncePerRequestFilter {

    private static final long WINDOW_MS = 60_000L;
    private static final int CLEANUP_THRESHOLD = 5_000;

    private final boolean enabled;
    private final int authRequestsPerMinute;
    private final int apiRequestsPerMinute;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Map<String, WindowCounter> counters = new ConcurrentHashMap<>();

    public RateLimitFilter(
            @Value("${app.rate-limit.enabled:true}") boolean enabled,
            @Value("${app.rate-limit.auth-requests-per-minute:20}") int authRequestsPerMinute,
            @Value("${app.rate-limit.api-requests-per-minute:120}") int apiRequestsPerMinute
    ) {
        this.enabled = enabled;
        this.authRequestsPerMinute = Math.max(1, authRequestsPerMinute);
        this.apiRequestsPerMinute = Math.max(1, apiRequestsPerMinute);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (!enabled) {
            return true;
        }
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        String uri = request.getRequestURI();
        return "/health".equals(uri)
                || uri.startsWith("/swagger-ui")
                || uri.startsWith("/v3/api-docs");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String uri = request.getRequestURI();
        boolean isAuthRoute = isAuthEndpoint(uri);
        int limit = isAuthRoute ? authRequestsPerMinute : apiRequestsPerMinute;
        String bucket = isAuthRoute ? "auth" : "api";
        String clientIp = extractClientIp(request);
        String key = bucket + ":" + clientIp;

        long now = System.currentTimeMillis();
        if (counters.size() > CLEANUP_THRESHOLD) {
            counters.entrySet().removeIf(entry -> now - entry.getValue().windowStartMs >= WINDOW_MS * 2);
        }

        WindowCounter counter = counters.compute(key, (k, existing) -> {
            if (existing == null || now - existing.windowStartMs >= WINDOW_MS) {
                return new WindowCounter(now);
            }
            return existing;
        });

        int currentCount = counter.count.incrementAndGet();
        long elapsedMs = now - counter.windowStartMs;
        long retryAfterSeconds = Math.max(1L, (WINDOW_MS - elapsedMs + 999L) / 1000L);
        long resetEpochSeconds = (counter.windowStartMs + WINDOW_MS) / 1000L;

        response.setHeader("X-RateLimit-Limit", String.valueOf(limit));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(Math.max(0, limit - currentCount)));
        response.setHeader("X-RateLimit-Reset", String.valueOf(resetEpochSeconds));

        if (currentCount > limit) {
            log.warn("Rate limit exceeded for IP [{}] on [{} {}] (bucket={}, count={}/{})",
                    clientIp, request.getMethod(), uri, bucket, currentCount, limit);

            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setHeader("Retry-After", String.valueOf(retryAfterSeconds));
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding("UTF-8");

            String message = String.format(
                    "Too many requests. Please wait %d second%s and try again.",
                    retryAfterSeconds,
                    retryAfterSeconds == 1 ? "" : "s"
            );
            objectMapper.writeValue(response.getWriter(), ApiResponse.error(message));
            return;
        }

        filterChain.doFilter(request, response);
    }

    private boolean isAuthEndpoint(String uri) {
        return uri.startsWith("/auth/")
                || uri.equals("/auth")
                || uri.startsWith("/api/v1/auth/")
                || uri.equals("/api/v1/auth");
    }

    private String extractClientIp(HttpServletRequest request) {
        String forwardedFor = request.getHeader("X-Forwarded-For");
        if (forwardedFor != null && !forwardedFor.isBlank()) {
            int commaIdx = forwardedFor.indexOf(',');
            String firstIp = commaIdx >= 0 ? forwardedFor.substring(0, commaIdx) : forwardedFor;
            if (!firstIp.isBlank()) {
                return firstIp.trim();
            }
        }
        String realIp = request.getHeader("X-Real-IP");
        if (realIp != null && !realIp.isBlank()) {
            return realIp.trim();
        }
        String remoteAddr = request.getRemoteAddr();
        return remoteAddr != null ? remoteAddr : "unknown";
    }

    private static final class WindowCounter {
        final long windowStartMs;
        final AtomicInteger count = new AtomicInteger(0);

        WindowCounter(long windowStartMs) {
            this.windowStartMs = windowStartMs;
        }
    }
}
