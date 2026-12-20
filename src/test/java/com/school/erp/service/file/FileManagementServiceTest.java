package com.school.erp.service.file;

import com.school.erp.dto.file.*;
import com.school.erp.entity.auth.User;
import com.school.erp.entity.auth.UserRole;
import com.school.erp.entity.file.FileAttachment;
import com.school.erp.entity.file.FileMetadata;
import com.school.erp.entity.superadmin.School;
import com.school.erp.enums.file.FileCategory;
import com.school.erp.enums.file.FileEntityType;
import com.school.erp.enums.file.FileStatus;
import com.school.erp.exception.ResourceNotFoundException;
import com.school.erp.repository.auth.UserRepository;
import com.school.erp.repository.file.FileAttachmentRepository;
import com.school.erp.repository.file.FileMetadataRepository;
import com.school.erp.repository.superadmin.SchoolRepository;
import com.school.erp.security.AuthContextService;
import com.school.erp.security.AuthenticatedUser;
import com.school.erp.storage.MockStorageProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayInputStream;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class FileManagementServiceTest {

    @Mock
    private FileMetadataRepository fileMetadataRepository;

    @Mock
    private FileAttachmentRepository fileAttachmentRepository;

    @Mock
    private SchoolRepository schoolRepository;

    @Mock
    private UserRepository userRepository;

    @Spy
    private MockStorageProvider storageProvider = new MockStorageProvider();

    @Mock
    private FileValidationService fileValidationService;

    @Mock
    private FileSignatureValidator fileSignatureValidator;

    @Mock
    private ClamAvScannerService clamAvScannerService;

    @Mock
    private FileSecurityService fileSecurityService;

    @Mock
    private FileAuditService fileAuditService;

    @Mock
    private AuthContextService authContextService;

    @Spy
    private FileStoragePathService fileStoragePathService = new FileStoragePathService();

    @InjectMocks
    private FileManagementService fileManagementService;

    private School school;
    private User user;
    private AuthenticatedUser authUser;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(fileManagementService, "defaultBucketName", "schooly-dev-files");
        ReflectionTestUtils.setField(fileManagementService, "downloadExpirationMinutes", 15);

        school = new School();
        school.setId(1L);

        user = new User();
        user.setId(10L);

        authUser = new AuthenticatedUser(10L, 1L, UserRole.ADMIN);
    }

    @Test
    @DisplayName("Should successfully initiate upload and return presigned URL")
    void testInitiateUpload_Success() {
        FileUploadInitRequest request = new FileUploadInitRequest(
                "student_transcript.pdf",
                "application/pdf",
                1024L,
                FileEntityType.STUDENT,
                5L,
                FileCategory.BIRTH_CERTIFICATE
        );

        when(authContextService.requireCurrentUser()).thenReturn(authUser);
        when(authContextService.resolveSchoolId(1L)).thenReturn(1L);
        when(fileValidationService.extractExtension("student_transcript.pdf")).thenReturn("pdf");
        when(schoolRepository.getReferenceById(1L)).thenReturn(school);
        when(userRepository.findById(10L)).thenReturn(Optional.of(user));

        FileUploadInitResponse response = fileManagementService.initiateUpload(request, "127.0.0.1");

        assertNotNull(response);
        assertNotNull(response.fileId());
        assertTrue(response.uploadUrl().contains("mock-s3-upload") || response.uploadUrl().contains("bucket=") || response.uploadUrl().contains("upload-token"));
        assertEquals("PUT", response.httpMethod());
        verify(fileMetadataRepository).save(any(FileMetadata.class));
        verify(fileAttachmentRepository).save(any(FileAttachment.class));
    }

    @Test
    @DisplayName("Should complete upload, verify signature, and activate file")
    void testCompleteUpload_Success() {
        UUID fileId = UUID.randomUUID();
        FileMetadata file = FileMetadata.builder()
                .id(fileId)
                .school(school)
                .originalFileName("report.pdf")
                .mimeType("application/pdf")
                .fileExtension("pdf")
                .bucketName("schooly-dev-files")
                .storageKey("schools/1/STUDENT/5/BIRTH_CERTIFICATE/" + fileId + ".pdf")
                .status(FileStatus.PENDING_UPLOAD)
                .fileSizeBytes(1024L)
                .build();

        // Put mock object into mock storage
        storageProvider.putMockObject("schooly-dev-files", file.getStorageKey(), "%PDF-1.4 sample content".getBytes(), "application/pdf");

        when(authContextService.requireCurrentUser()).thenReturn(authUser);
        when(fileMetadataRepository.findByIdAndDeletedAtIsNull(fileId)).thenReturn(Optional.of(file));
        when(fileAttachmentRepository.findByFileId(fileId)).thenReturn(Optional.empty());

        FileResponseDto response = fileManagementService.completeUpload(fileId, new FileUploadCompleteRequest("sha256-hash"), "127.0.0.1");

        assertNotNull(response);
        assertEquals(FileStatus.ACTIVE, file.getStatus());
        assertEquals("sha256-hash", file.getChecksumSha256());
        verify(fileMetadataRepository).save(file);
    }

    @ParameterizedTest
    @EnumSource(value = FileCategory.class, names = {"HOMEWORK_ATTACHMENT", "SUBMISSION_ATTACHMENT", "STAFF_CERTIFICATE", "OTHER"})
    void completingAnAttachmentDoesNotSupersedeOtherFilesInItsCategory(FileCategory category) {
        UUID fileId = UUID.randomUUID();
        String bucket = "schooly-dev-files";
        String key = "schools/1/fixtures/" + fileId + ".pdf";
        FileMetadata file = FileMetadata.builder().id(fileId).school(school).originalFileName("attachment.pdf")
                .mimeType("application/pdf").fileExtension("pdf").bucketName(bucket).storageKey(key)
                .status(FileStatus.PENDING_UPLOAD).fileSizeBytes(24L).build();
        FileAttachment attachment = FileAttachment.builder().school(school).file(file)
                .entityId(5L).entityType(FileEntityType.HOMEWORK_ASSIGNMENT).category(category).build();
        byte[] pdf = "%PDF-1.4 attachment".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        when(authContextService.requireCurrentUser()).thenReturn(authUser);
        when(fileMetadataRepository.findByIdAndDeletedAtIsNull(fileId)).thenReturn(Optional.of(file));
        when(fileAttachmentRepository.findByFileId(fileId)).thenReturn(Optional.of(attachment));
        doReturn(true).when(storageProvider).doesObjectExist(bucket, key);
        doReturn(new com.school.erp.storage.StorageObjectMetadata(pdf.length, "application/pdf", "test",
                java.time.Instant.now())).when(storageProvider).getObjectMetadata(bucket, key);
        doAnswer(invocation -> new ByteArrayInputStream(pdf)).when(storageProvider).getObjectInputStream(bucket, key);

        assertEquals(FileStatus.ACTIVE, fileManagementService.completeUpload(fileId, null, "127.0.0.1").status());
        verify(fileAttachmentRepository, never()).findBySchoolIdAndEntityTypeAndEntityIdAndCategoryOrderByDisplayOrderAsc(
                any(), any(), any(), any());
        verify(fileMetadataRepository).save(file);
    }

    @Test
    @DisplayName("Should generate presigned download URL for active file")
    void testGetDownloadUrl_Success() {
        UUID fileId = UUID.randomUUID();
        FileMetadata file = FileMetadata.builder()
                .id(fileId)
                .school(school)
                .originalFileName("cert.pdf")
                .mimeType("application/pdf")
                .bucketName("schooly-dev-files")
                .storageKey("schools/1/STUDENT/5/BIRTH_CERTIFICATE/" + fileId + ".pdf")
                .status(FileStatus.ACTIVE)
                .fileSizeBytes(2048L)
                .build();

        when(authContextService.requireCurrentUser()).thenReturn(authUser);
        when(fileMetadataRepository.findByIdAndDeletedAtIsNull(fileId)).thenReturn(Optional.of(file));

        doReturn(true).when(storageProvider).doesObjectExist(file.getBucketName(), file.getStorageKey());
        FileDownloadResponse response = fileManagementService.getDownloadUrl(fileId, true, "127.0.0.1");

        assertNotNull(response);
        assertTrue(response.isInline());
        assertTrue(response.downloadUrl().contains("disposition=inline"));
    }

    @Test
    void missingAttachmentDoesNotGenerateDownloadUrl() {
        UUID fileId = UUID.randomUUID();
        FileMetadata file = FileMetadata.builder().id(fileId).status(FileStatus.ACTIVE)
                .bucketName("schooly-dev-files").storageKey(fileId + ".pdf").build();
        when(authContextService.requireCurrentUser()).thenReturn(authUser);
        when(fileMetadataRepository.findByIdAndDeletedAtIsNull(fileId)).thenReturn(Optional.of(file));

        assertThrows(ResourceNotFoundException.class,
                () -> fileManagementService.getDownloadUrl(fileId, true, "127.0.0.1"));
        verify(fileSecurityService).validateAccess(file, authUser);
        verifyNoInteractions(fileAuditService);
    }

    @Test
    void pdfPreviewReturnsTheStoredObjectAfterCheckingAccess() {
        UUID fileId = UUID.randomUUID();
        FileMetadata file = FileMetadata.builder().id(fileId).status(FileStatus.ACTIVE)
                .mimeType("application/pdf").bucketName("schooly-dev-files").storageKey(fileId + ".pdf").build();
        byte[] bytes = "%PDF-1.7 stored object".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        when(authContextService.requireCurrentUser()).thenReturn(authUser);
        when(fileMetadataRepository.findByIdAndDeletedAtIsNull(fileId)).thenReturn(Optional.of(file));
        doReturn(new ByteArrayInputStream(bytes)).when(storageProvider).getObjectInputStream(file.getBucketName(), file.getStorageKey());

        assertArrayEquals(bytes, fileManagementService.getPdfPreview(fileId, "127.0.0.1"));
        verify(fileSecurityService).validateAccess(file, authUser);
        verify(fileSignatureValidator).validateFileSignature(any(), eq("application/pdf"), eq("pdf"));
    }

    @Test
    @DisplayName("Should soft delete file and unlink attachment")
    void testDeleteFile_Success() {
        UUID fileId = UUID.randomUUID();
        FileMetadata file = FileMetadata.builder()
                .id(fileId)
                .school(school)
                .status(FileStatus.ACTIVE)
                .build();

        when(authContextService.requireCurrentUser()).thenReturn(authUser);
        when(fileMetadataRepository.findByIdAndDeletedAtIsNull(fileId)).thenReturn(Optional.of(file));

        fileManagementService.deleteFile(fileId, "127.0.0.1");

        assertEquals(FileStatus.DELETED, file.getStatus());
        assertNotNull(file.getDeletedAt());
        verify(fileAttachmentRepository).deleteByFileId(fileId);
        verify(fileMetadataRepository).save(file);
    }

    @Test
    @DisplayName("Should resolve target schoolId from entityId when SUPER_ADMIN uploads institutional school document")
    void testInitiateUpload_SuperAdminSchoolDocument_UsesEntityIdAsSchoolId() {
        AuthenticatedUser superAdmin = new AuthenticatedUser(1L, null, UserRole.SUPER_ADMIN);
        School targetSchool = new School();
        targetSchool.setId(42L);

        FileUploadInitRequest request = new FileUploadInitRequest(
                "dpa_signed.pdf",
                "application/pdf",
                4096L,
                FileEntityType.SCHOOL,
                42L,
                FileCategory.SCHOOL_DPA
        );

        when(authContextService.requireCurrentUser()).thenReturn(superAdmin);
        when(authContextService.resolveSchoolId(42L)).thenReturn(42L);
        when(fileValidationService.extractExtension("dpa_signed.pdf")).thenReturn("pdf");
        when(schoolRepository.getReferenceById(42L)).thenReturn(targetSchool);
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));

        FileUploadInitResponse response = fileManagementService.initiateUpload(request, "127.0.0.1");

        assertNotNull(response);
        assertTrue(response.storageKey().startsWith("schools/42/school/documents/data-processing-agreements/"));
        verify(authContextService).resolveSchoolId(42L);
    }

    @Test
    @DisplayName("Should list all active SCHOOL documents across schools for SUPER_ADMIN when entityId is null")
    void testListFiles_SuperAdminAllSchoolDocuments() {
        AuthenticatedUser superAdmin = new AuthenticatedUser(1L, null, UserRole.SUPER_ADMIN);
        School targetSchool = new School();
        targetSchool.setId(42L);

        FileMetadata meta = FileMetadata.builder()
                .id(UUID.randomUUID())
                .school(targetSchool)
                .originalFileName("pan_card.pdf")
                .mimeType("application/pdf")
                .fileExtension("pdf")
                .fileSizeBytes(2048L)
                .status(FileStatus.ACTIVE)
                .storageKey("schools/42/school/documents/pan-cards/file.pdf")
                .build();
        FileAttachment att = FileAttachment.builder()
                .id(1L)
                .school(targetSchool)
                .file(meta)
                .entityType(FileEntityType.SCHOOL)
                .entityId(42L)
                .category(FileCategory.SCHOOL_PAN_CARD)
                .build();

        when(authContextService.requireCurrentUser()).thenReturn(superAdmin);
        when(authContextService.resolveSchoolId(null)).thenReturn(1L);
        when(fileAttachmentRepository.findByEntityTypeOrderByCreatedAtDesc(FileEntityType.SCHOOL))
                .thenReturn(java.util.List.of(att));

        var page = fileManagementService.listFiles(new FileFilterRequest(
                FileEntityType.SCHOOL, null, null, null, 0, 20
        ));

        assertEquals(1, page.getTotalElements());
        assertEquals(42L, page.getContent().get(0).schoolId());
        assertEquals(FileCategory.SCHOOL_PAN_CARD, page.getContent().get(0).category());
    }
}

