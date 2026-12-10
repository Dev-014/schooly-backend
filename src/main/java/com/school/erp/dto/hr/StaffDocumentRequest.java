package com.school.erp.dto.hr;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StaffDocumentRequest {
    @NotBlank(message = "Document type is required")
    private String documentType;

    @NotBlank(message = "File name is required")
    @JsonAlias("title")
    private String fileName;

    @NotBlank(message = "File URL is required")
    private String fileUrl;
}
