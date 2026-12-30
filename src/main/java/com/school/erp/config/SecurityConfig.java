package com.school.erp.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.config.http.SessionCreationPolicy;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import com.school.erp.security.JwtAuthenticationFilter;
import com.school.erp.security.RateLimitFilter;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final RateLimitFilter rateLimitFilter;

    public SecurityConfig(
            JwtAuthenticationFilter jwtAuthenticationFilter,
            RateLimitFilter rateLimitFilter
    ) {
        this.jwtAuthenticationFilter = jwtAuthenticationFilter;
        this.rateLimitFilter = rateLimitFilter;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public org.springframework.boot.web.servlet.FilterRegistrationBean<JwtAuthenticationFilter> registration(JwtAuthenticationFilter filter) {
        org.springframework.boot.web.servlet.FilterRegistrationBean<JwtAuthenticationFilter> registration = new org.springframework.boot.web.servlet.FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public org.springframework.boot.web.servlet.FilterRegistrationBean<RateLimitFilter> rateLimitFilterRegistration(RateLimitFilter filter) {
        org.springframework.boot.web.servlet.FilterRegistrationBean<RateLimitFilter> registration = new org.springframework.boot.web.servlet.FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
            .cors(org.springframework.security.config.Customizer.withDefaults())
            .csrf(csrf -> csrf.disable())
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                // Allow async & error dispatches (e.g., SseEmitter completions/heartbeats)
                .dispatcherTypeMatchers(
                    jakarta.servlet.DispatcherType.ASYNC,
                    jakarta.servlet.DispatcherType.ERROR
                ).permitAll()
                // Authenticated account self-service endpoints must be matched BEFORE /auth/** permitAll
                .requestMatchers("/auth/me", "/auth/me/**", "/api/v1/auth/me", "/api/v1/auth/me/**").authenticated()
                // Public endpoints (e.g., auth, health, onboarding, students, staff, swagger, catalog)
                .requestMatchers(
                    "/auth/**", "/api/v1/auth/**", "/onboarding/**", "/api/v1/onboarding/**",
                    "/api/online-admissions/**",
                    "/api/v1/files/mock-s3-upload", "/api/v1/files/mock-s3-upload/**",
                    "/api/v1/files/mock-s3-download", "/api/v1/files/mock-s3-download/**",
                    "/health",
                    "/v3/api-docs", "/v3/api-docs/**",
                    "/swagger-ui", "/swagger-ui/**", "/swagger-ui.html",
                    "/api/auth/**", "/api/onboarding/**",
                    "/api/v1/finance/payments/webhook",
                    "/api/v1/webhooks/razorpay", "/api/v1/webhooks/razorpay/schools/*",
                    "/webjars/**", "/error", "/"
                ).permitAll()
                .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/v1/public/inquiries", "/api/public/inquiries").permitAll()
                .requestMatchers(org.springframework.http.HttpMethod.GET, "/api/v1/cms/**", "/api/cms/**").permitAll()
                // Secure by default: any new endpoint requires an authenticated JWT principal
                .anyRequest().authenticated()
            )
            .headers(headers -> headers
                .referrerPolicy(referrer -> referrer.policy(
                    org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER))
            )
            .addFilterBefore(rateLimitFilter, UsernamePasswordAuthenticationFilter.class)
            .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }
}
