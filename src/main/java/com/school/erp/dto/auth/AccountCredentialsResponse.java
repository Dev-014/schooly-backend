package com.school.erp.dto.auth;

import java.time.LocalDateTime;
import java.util.List;

public record AccountCredentialsResponse(
        Long userId,
        String name,
        String username,
        String email,
        String phone,
        String admissionNo,
        boolean hasPassword,
        LocalDateTime passwordUpdatedAt,
        List<String> roles
) {}
