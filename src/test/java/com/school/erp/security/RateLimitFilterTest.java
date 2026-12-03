package com.school.erp.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class RateLimitFilterTest {

    @Test
    void allowsRequestsWithinAuthLimitAndBlocksExcessWith429Json() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(true, 2, 10);

        for (int i = 1; i <= 2; i++) {
            MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/send-otp");
            req.setRemoteAddr("10.0.0.1");
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(req, res, new MockFilterChain());

            assertThat(res.getStatus()).isEqualTo(200);
            assertThat(res.getHeader("X-RateLimit-Limit")).isEqualTo("2");
            assertThat(res.getHeader("X-RateLimit-Remaining")).isEqualTo(String.valueOf(2 - i));
        }

        // 3rd request should be blocked with 429 + Retry-After + ApiResponse error JSON
        MockHttpServletRequest blockedReq = new MockHttpServletRequest("POST", "/api/v1/auth/send-otp");
        blockedReq.setRemoteAddr("10.0.0.1");
        MockHttpServletResponse blockedRes = new MockHttpServletResponse();
        filter.doFilter(blockedReq, blockedRes, new MockFilterChain());

        assertThat(blockedRes.getStatus()).isEqualTo(429);
        assertThat(blockedRes.getHeader("Retry-After")).isNotBlank();
        assertThat(blockedRes.getHeader("X-RateLimit-Remaining")).isEqualTo("0");
        assertThat(blockedRes.getContentType()).startsWith("application/json");
        assertThat(blockedRes.getContentAsString()).contains("\"status\":\"error\"");
        assertThat(blockedRes.getContentAsString()).contains("Too many requests");
    }

    @Test
    void isolatesBucketsBetweenClientIpsAndSkipsHealthAndOptions() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(true, 1, 5);

        MockHttpServletRequest ip1Req = new MockHttpServletRequest("POST", "/auth/refresh");
        ip1Req.addHeader("X-Forwarded-For", "203.0.113.10, 10.0.0.5");
        MockHttpServletResponse ip1Res = new MockHttpServletResponse();
        filter.doFilter(ip1Req, ip1Res, new MockFilterChain());
        assertThat(ip1Res.getStatus()).isEqualTo(200);

        // Different IP should still be allowed
        MockHttpServletRequest ip2Req = new MockHttpServletRequest("POST", "/auth/refresh");
        ip2Req.addHeader("X-Forwarded-For", "203.0.113.20");
        MockHttpServletResponse ip2Res = new MockHttpServletResponse();
        filter.doFilter(ip2Req, ip2Res, new MockFilterChain());
        assertThat(ip2Res.getStatus()).isEqualTo(200);

        // /health and OPTIONS preflight should bypass rate limiter even for ip1
        for (int i = 0; i < 3; i++) {
            MockHttpServletRequest healthReq = new MockHttpServletRequest("GET", "/health");
            healthReq.addHeader("X-Forwarded-For", "203.0.113.10");
            MockHttpServletResponse healthRes = new MockHttpServletResponse();
            filter.doFilter(healthReq, healthRes, new MockFilterChain());
            assertThat(healthRes.getStatus()).isEqualTo(200);
            assertThat(healthRes.getHeader("X-RateLimit-Limit")).isNull();

            MockHttpServletRequest optionsReq = new MockHttpServletRequest("OPTIONS", "/api/v1/auth/send-otp");
            optionsReq.addHeader("X-Forwarded-For", "203.0.113.10");
            MockHttpServletResponse optionsRes = new MockHttpServletResponse();
            filter.doFilter(optionsReq, optionsRes, new MockFilterChain());
            assertThat(optionsRes.getStatus()).isEqualTo(200);
        }
    }
}
