package com.school.erp.controller.file;

import com.school.erp.api.ApiResponse;
import com.school.erp.api.PaginationMeta;
import com.school.erp.dto.file.*;
import com.school.erp.enums.file.FileCategory;
import com.school.erp.enums.file.FileEntityType;
import com.school.erp.enums.file.FileStatus;
import com.school.erp.exception.ResourceNotFoundException;
import com.school.erp.security.PermissionRequired;
import com.school.erp.security.AuthContextService;
import com.school.erp.service.file.FileManagementService;
import com.school.erp.storage.ObjectStorageProvider;
import com.school.erp.storage.StorageObjectMetadata;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;

import java.io.InputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

@Slf4j
@RestController
@RequestMapping("/api/v1/files")
@RequiredArgsConstructor
@Tag(name = "Centralized File Management", description = "Direct-to-S3 uploads, secure downloads, validation, and lifecycle management")
public class FileController {

    private final FileManagementService fileManagementService;
    private final AuthContextService authContextService;
    private final ObjectStorageProvider objectStorageProvider;

    @PostMapping("/upload-init")
    @PermissionRequired({
            "files.file.upload",
            "income.transaction.edit",
            "expense.transaction.edit",
            "student_info.student_admission.edit",
            "homework.homework_list.edit",
            "homework.classwork.edit",
            "leave_management.student_leaves.edit",
            "leave_management.staff_leaves.edit",
            "staff_hr.apply_leave.view"
    })
    @Operation(summary = "Initiate file upload and obtain short-lived presigned S3 upload URL")
    public ResponseEntity<ApiResponse<FileUploadInitResponse>> initiateUpload(
            @Valid @RequestBody FileUploadInitRequest request,
            HttpServletRequest servletRequest
    ) {
        String clientIp = servletRequest.getRemoteAddr();
        FileUploadInitResponse response = fileManagementService.initiateUpload(request, clientIp);
        return ResponseEntity.ok(ApiResponse.success(response, "Upload initiated successfully"));
    }

    @RequestMapping(value = {"/mock-s3-upload", "/mock-s3-upload/**"}, method = {RequestMethod.PUT, RequestMethod.POST})
    @Operation(summary = "Mock S3 upload endpoint for local development without real AWS credentials")
    public ResponseEntity<Void> mockS3Upload(
            @RequestParam(required = false) String bucket,
            @RequestParam(required = false) String key,
            HttpServletRequest request
    ) throws Exception {
        byte[] content = request.getInputStream().readAllBytes();
        String contentType = request.getContentType();

        if (!StringUtils.hasText(key)) {
            String uri = request.getRequestURI();
            String prefix = "/api/v1/files/mock-s3-upload/";
            if (uri.contains(prefix)) {
                key = uri.substring(uri.indexOf(prefix) + prefix.length());
                key = URLDecoder.decode(key, StandardCharsets.UTF_8).replace("_", "/");
            }
        }
        if (!StringUtils.hasText(bucket)) {
            bucket = "schooly-local-files";
        }

        if (StringUtils.hasText(key)) {
            objectStorageProvider.putObject(bucket, key, content, contentType);
            log.info("Mock S3 uploaded successfully: bucket={}, key={}, size={} bytes, contentType={}",
                    bucket, key, content.length, contentType);
        }
        return ResponseEntity.ok().build();
    }

    @GetMapping(value = {"/mock-s3-download", "/mock-s3-download/**"})
    @Operation(summary = "Mock S3 download endpoint for local development without real AWS credentials")
    public ResponseEntity<byte[]> mockS3Download(
            @RequestParam(required = false) String bucket,
            @RequestParam(required = false) String key,
            @RequestParam(defaultValue = "inline") String disposition,
            @RequestParam(required = false) String file,
            HttpServletRequest request
    ) {
        if (!StringUtils.hasText(key)) {
            String uri = request.getRequestURI();
            String prefix = "/api/v1/files/mock-s3-download/";
            if (uri.contains(prefix)) {
                key = uri.substring(uri.indexOf(prefix) + prefix.length());
                key = URLDecoder.decode(key, StandardCharsets.UTF_8).replace("_", "/");
            }
        }
        if (!StringUtils.hasText(bucket)) {
            bucket = "schooly-local-files";
        }
        if (!StringUtils.hasText(file)) {
            file = (key != null && key.contains("/")) ? key.substring(key.lastIndexOf('/') + 1) : "document";
        }

        try {
            if (StringUtils.hasText(key) && objectStorageProvider.doesObjectExist(bucket, key)) {
                StorageObjectMetadata metadata = objectStorageProvider.getObjectMetadata(bucket, key);
                byte[] bytes;
                try (InputStream is = objectStorageProvider.getObjectInputStream(bucket, key)) {
                    bytes = is.readAllBytes();
                }
                if (bytes.length == 0) {
                    throw new ResourceNotFoundException("Attachment unavailable");
                }

                org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
                String contentType = metadata.contentType();
                if (!StringUtils.hasText(contentType) || "application/octet-stream".equals(contentType)) {
                    contentType = org.springframework.http.MediaTypeFactory.getMediaType(file)
                            .map(org.springframework.http.MediaType::toString)
                            .orElse("application/octet-stream");
                }
                headers.set(org.springframework.http.HttpHeaders.CONTENT_TYPE, contentType);
                headers.setContentDisposition(
                        "inline".equalsIgnoreCase(disposition)
                                ? org.springframework.http.ContentDisposition.inline().filename(file).build()
                                : org.springframework.http.ContentDisposition.attachment().filename(file).build()
                );
                return new ResponseEntity<>(bytes, headers, org.springframework.http.HttpStatus.OK);
            }
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException("Could not read the attachment", e);
        }
        throw new ResourceNotFoundException("Attachment unavailable");
    }

    @PostMapping("/{fileId}/complete")
    @PermissionRequired({
            "files.file.upload",
            "income.transaction.edit",
            "expense.transaction.edit",
            "student_info.student_admission.edit",
            "homework.homework_list.edit",
            "homework.classwork.edit",
            "leave_management.student_leaves.edit",
            "leave_management.staff_leaves.edit",
            "staff_hr.apply_leave.view"
    })
    @Operation(summary = "Complete upload, verify S3 object, validate signatures, scan malware, and activate file")
    public ResponseEntity<ApiResponse<FileResponseDto>> completeUpload(
            @PathVariable UUID fileId,
            @RequestBody(required = false) FileUploadCompleteRequest request,
            HttpServletRequest servletRequest
    ) {
        String clientIp = servletRequest.getRemoteAddr();
        FileResponseDto response = fileManagementService.completeUpload(fileId, request, clientIp);
        return ResponseEntity.ok(ApiResponse.success(response, "File verified and activated successfully"));
    }

    @GetMapping("/{fileId}")
    @PermissionRequired({
            "files.file.view",
            "income.transaction.view",
            "expense.transaction.view",
            "homework.homework_list.view",
            "homework.classwork.view",
            "leave_management.student_leaves.view",
            "leave_management.staff_leaves.view"
    })
    @Operation(summary = "Get file metadata")
    public ResponseEntity<ApiResponse<FileResponseDto>> getFileMetadata(@PathVariable UUID fileId) {
        FileResponseDto response = fileManagementService.getFileMetadata(fileId);
        return ResponseEntity.ok(ApiResponse.success(response, "File metadata retrieved"));
    }

    @GetMapping("/{fileId}/download")
    @PermissionRequired({
            "files.file.download",
            "files.file.view",
            "income.transaction.view",
            "expense.transaction.view",
            "homework.homework_list.view",
            "homework.classwork.view",
            "leave_management.student_leaves.view",
            "leave_management.staff_leaves.view"
    })
    @Operation(summary = "Generate short-lived presigned download or preview URL")
    public ResponseEntity<ApiResponse<FileDownloadResponse>> getDownloadUrl(
            @PathVariable UUID fileId,
            @RequestParam(defaultValue = "false") boolean preview,
            HttpServletRequest servletRequest
    ) {
        String clientIp = servletRequest.getRemoteAddr();
        FileDownloadResponse response = fileManagementService.getDownloadUrl(fileId, preview, clientIp);
        return ResponseEntity.ok(ApiResponse.success(response, "Presigned download URL generated"));
    }

    @GetMapping("/{fileId}/preview")
    @PermissionRequired({
            "files.file.download",
            "files.file.view",
            "income.transaction.view",
            "expense.transaction.view",
            "homework.homework_list.view",
            "homework.classwork.view",
            "leave_management.student_leaves.view",
            "leave_management.staff_leaves.view"
    })
    @Operation(summary = "Read a PDF for an authenticated document preview")
    public ResponseEntity<byte[]> getPdfPreview(@PathVariable UUID fileId, HttpServletRequest servletRequest) {
        byte[] pdf = fileManagementService.getPdfPreview(fileId, servletRequest.getRemoteAddr());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.APPLICATION_PDF)
                .body(pdf);
    }

    @GetMapping
    @PermissionRequired({
            "files.file.view",
            "income.transaction.view",
            "expense.transaction.view",
            "homework.homework_list.view",
            "homework.classwork.view",
            "leave_management.student_leaves.view",
            "leave_management.staff_leaves.view"
    })
    @Operation(summary = "List and filter files by entity, category, or status")
    public ResponseEntity<ApiResponse<List<FileResponseDto>>> listFiles(
            @RequestParam(required = false) FileEntityType entityType,
            @RequestParam(required = false) Long entityId,
            @RequestParam(required = false) FileCategory category,
            @RequestParam(required = false) FileStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        FileFilterRequest filterRequest = new FileFilterRequest(entityType, entityId, category, status, page, size);
        Page<FileResponseDto> pageResult = fileManagementService.listFiles(filterRequest);

        PaginationMeta pagination = new PaginationMeta(
                pageResult.getNumber(),
                pageResult.getSize(),
                pageResult.getTotalElements()
        );

        return ResponseEntity.ok(ApiResponse.success(pageResult.getContent(), "Files retrieved successfully", pagination));
    }

    @PostMapping("/{fileId}/replace")
    @PermissionRequired("files.file.replace")
    @Operation(summary = "Replace an existing file with a new version")
    public ResponseEntity<ApiResponse<FileUploadInitResponse>> replaceFile(
            @PathVariable UUID fileId,
            @Valid @RequestBody FileUploadInitRequest newFileRequest,
            HttpServletRequest servletRequest
    ) {
        String clientIp = servletRequest.getRemoteAddr();
        FileUploadInitResponse response = fileManagementService.replaceFile(fileId, newFileRequest, clientIp);
        return ResponseEntity.ok(ApiResponse.success(response, "Replacement upload initiated"));
    }

    @DeleteMapping("/{fileId}")
    @PermissionRequired("files.file.delete")
    @Operation(summary = "Soft delete file and unlink attachment")
    public ResponseEntity<ApiResponse<Void>> deleteFile(
            @PathVariable UUID fileId,
            HttpServletRequest servletRequest
    ) {
        String clientIp = servletRequest.getRemoteAddr();
        fileManagementService.deleteFile(fileId, clientIp);
        return ResponseEntity.ok(ApiResponse.success(null, "File deleted successfully"));
    }

    @PostMapping("/initialize-folders")
    @PermissionRequired("files.file.upload")
    @Operation(summary = "Initialize standard use-case folders for a school in S3")
    public ResponseEntity<ApiResponse<String>> initializeSchoolFolders(
            @RequestParam(required = false) Long schoolId
    ) {
        Long targetSchoolId = schoolId != null ? schoolId : authContextService.requireCurrentUser().schoolId();
        if (targetSchoolId == null) {
            throw new IllegalArgumentException("schoolId is required to initialize bucket folders");
        }
        fileManagementService.initializeSchoolBucketFolders(targetSchoolId);
        return ResponseEntity.ok(ApiResponse.success("Standard use-case folders initialized successfully", "Folders created"));
    }
}
