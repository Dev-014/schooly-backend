package com.school.erp.dto.auth;

import jakarta.validation.constraints.NotBlank;

public record CredentialLoginRequest(
        @NotBlank(message = "Email, mobile number, or username is required")
        String identifier,
        @NotBlank(message = "Password is required")
        String password
) {}
