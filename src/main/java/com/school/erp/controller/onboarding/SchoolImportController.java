package com.school.erp.controller.onboarding;

import com.school.erp.api.ApiResponse;
import com.school.erp.service.importing.SchoolImportService;
import com.school.erp.service.importing.SchoolImportService.Dataset;
import com.school.erp.service.importing.SchoolImportService.Job;
import com.school.erp.service.importing.SchoolImportService.Page;
import com.school.erp.service.importing.SchoolImportService.RowResult;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/schools/{schoolId}/imports")
public class SchoolImportController {
    private final SchoolImportService imports;

    @GetMapping("/students/{studentId}/guardian-contacts")
    public ApiResponse<List<SchoolImportService.GuardianContact>> guardianContacts(
            @PathVariable long schoolId, @PathVariable long studentId) {
        return ApiResponse.success(imports.guardianContacts(schoolId, studentId), "Imported guardian contacts");
    }

    @GetMapping("/datasets")
    public ApiResponse<List<Dataset>> datasets(@PathVariable long schoolId) {
        return ApiResponse.success(imports.datasets(schoolId), "Import datasets");
    }

    @GetMapping(value = "/templates/{dataset}", produces = "text/csv")
    public String template(@PathVariable long schoolId, @PathVariable String dataset) {
        return imports.datasets(schoolId).stream().filter(item -> item.code().equals(dataset))
                .findFirst().map(item -> String.join(",", item.headers()) + "\r\n")
                .orElseThrow(() -> new com.school.erp.exception.ResourceNotFoundException("Import template not found."));
    }

    @PostMapping(value = "/jobs", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ApiResponse<Job> upload(@PathVariable long schoolId, @RequestParam String dataset,
                                  @RequestParam int version, @RequestParam(required = false) Long academicYearId,
                                  @RequestParam(required = false) Long classId,
                                  @RequestParam(required = false) Long sectionId,
                                  @RequestParam(required = false) String roleId,
                                  @RequestParam MultipartFile file) {
        return ApiResponse.success(
                imports.upload(schoolId, dataset, version, academicYearId, classId, sectionId, roleId, file),
                "CSV queued for validation");
    }

    @GetMapping("/jobs")
    public ApiResponse<Page<Job>> history(@PathVariable long schoolId, @RequestParam(defaultValue = "0") int offset,
                                          @RequestParam(required = false) String dataset) {
        return ApiResponse.success(imports.history(schoolId, offset, dataset), "Import history");
    }

    @GetMapping("/jobs/{jobId}")
    public ApiResponse<Job> get(@PathVariable long schoolId, @PathVariable long jobId) {
        return ApiResponse.success(imports.get(schoolId, jobId), "Import job");
    }

    @GetMapping("/jobs/{jobId}/preview")
    public ApiResponse<Page<RowResult>> preview(@PathVariable long schoolId, @PathVariable long jobId,
                                                @RequestParam(defaultValue = "0") int offset) {
        return ApiResponse.success(imports.rows(schoolId, jobId, offset, false), "Import preview rows");
    }

    @GetMapping("/jobs/{jobId}/errors")
    public ApiResponse<Page<RowResult>> errors(@PathVariable long schoolId, @PathVariable long jobId,
                                               @RequestParam(defaultValue = "0") int offset) {
        return ApiResponse.success(imports.rows(schoolId, jobId, offset, true), "Import errors");
    }

    @PostMapping("/jobs/{jobId}/discard")
    public ApiResponse<Job> discard(@PathVariable long schoolId, @PathVariable long jobId) {
        return ApiResponse.success(imports.discard(schoolId, jobId), "Import draft discarded");
    }

    public record Confirmation(@NotBlank @Pattern(regexp = "[a-f0-9]{64}") String revision) {}

    @PostMapping("/jobs/{jobId}/confirm")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ApiResponse<Job> confirm(@PathVariable long schoolId, @PathVariable long jobId,
                                    @Valid @RequestBody Confirmation confirmation) {
        return ApiResponse.success(imports.confirm(schoolId, jobId, confirmation.revision()), "Import confirmation accepted");
    }
}
