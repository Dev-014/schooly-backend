package com.school.erp.dto.auth;

import com.fasterxml.jackson.annotation.JsonProperty;

import lombok.Data;

@Data
public class RoleDto {
    private String id;
    private String name;
    private String code;
    private String description;
    private com.school.erp.entity.auth.RoleArchetype archetype;
    @JsonProperty("isSystemRole")
    private boolean isSystemRole;
    private boolean active;
    private int userCount;
}
