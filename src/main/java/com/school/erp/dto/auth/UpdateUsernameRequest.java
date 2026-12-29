package com.school.erp.dto.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record UpdateUsernameRequest(
        @NotBlank(message = "Username is required")
        @Pattern(
                regexp = "^[a-zA-Z0-9._-]{3,32}$",
                message = "Username must be 3-32 characters and contain only letters, numbers, dots, underscores, or hyphens"
        )
        String username
) {}
