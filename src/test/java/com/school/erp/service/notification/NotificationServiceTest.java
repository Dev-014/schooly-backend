package com.school.erp.service.notification;

import com.school.erp.dto.notification.CreateNotificationRequest;
import com.school.erp.dto.notification.NotificationCountResponse;
import com.school.erp.dto.notification.NotificationResponse;
import com.school.erp.entity.auth.User;
import com.school.erp.entity.auth.UserRole;
import com.school.erp.entity.auth.UserSchoolRole;
import com.school.erp.entity.notification.Notification;
import com.school.erp.entity.notification.NotificationCategory;
import com.school.erp.entity.notification.NotificationDeviceToken;
import com.school.erp.entity.notification.NotificationPriority;
import com.school.erp.entity.notification.NotificationType;
import com.school.erp.repository.auth.UserRepository;
import com.school.erp.repository.auth.UserSchoolRoleRepository;
import com.school.erp.repository.notification.NotificationRepository;
import com.school.erp.repository.notification.NotificationDeviceTokenRepository;
import com.school.erp.security.AuthenticatedUser;
import com.school.erp.security.AuthContextHolder;
import com.school.erp.entity.auth.Role;
import com.school.erp.entity.auth.RoleArchetype;
import com.school.erp.entity.auth.UserRoleMapping;
import com.school.erp.entity.auth.UserAssignment;
import com.school.erp.entity.hr.Staff;
import com.school.erp.entity.student.Student;
import com.school.erp.entity.academic.SchoolClass;
import com.school.erp.repository.academic.ClassTeacherAssignmentRepository;
import com.school.erp.repository.auth.UserAssignmentRepository;
import com.school.erp.repository.auth.UserRoleMappingRepository;
import com.school.erp.repository.student.StudentParentRepository;
import com.school.erp.service.auth.AuthorizationService;
import org.junit.jupiter.api.AfterEach;
import com.school.erp.service.notification.impl.NotificationServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    @Mock
    private NotificationRepository notificationRepository;

    @Mock
    private UserSchoolRoleRepository userSchoolRoleRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private FcmPushService fcmPushService;

    @Mock
    private NotificationSseService notificationSseService;

    @Mock private StudentParentRepository studentParentRepository;
    @Mock private ClassTeacherAssignmentRepository classTeacherAssignmentRepository;
    @Mock private UserAssignmentRepository userAssignmentRepository;
    @Mock private UserRoleMappingRepository userRoleMappingRepository;
    @Mock private AuthorizationService authorizationService;

    @InjectMocks
    private NotificationServiceImpl notificationService;

    private Notification sampleNotification;

    @BeforeEach
    void setUp() {
        AuthContextHolder.set(new AuthenticatedUser(7L, 1L, UserRole.PARENT));
        sampleNotification = Notification.builder()
                .id(1L)
                .schoolId(1L)
                .userId(7L)
                .targetRole("PARENT")
                .title("New Homework: Mathematics")
                .message("Exercise 4.2 due tomorrow")
                .notificationType(NotificationType.HOMEWORK_ASSIGNED)
                .category(NotificationCategory.ACADEMIC)
                .priority(NotificationPriority.NORMAL)
                .isRead(false)
                .actorId(3L)
                .actorRole("TEACHER")
                .actorName("Sarah Teacher")
                .actionUrl("/homework")
                .actionType("NAVIGATE")
                .entityType("HOMEWORK")
                .entityId(101L)
                .createdAt(LocalDateTime.now().minusMinutes(10))
                .build();
    }

    @AfterEach
    void tearDown() {
        AuthContextHolder.clear();
    }

    @Test
    void getNotifications_ReturnsFilteredPage() {
        Pageable pageable = PageRequest.of(0, 10);
        Page<Notification> mockPage = new PageImpl<>(List.of(sampleNotification), pageable, 1);

        when(notificationRepository.filterVisible(
                eq(1L), eq(7L), eq("PARENT"), eq(NotificationPolicy.allowedTypes("PARENT")), eq(false), eq(NotificationCategory.ACADEMIC),
                eq(NotificationType.HOMEWORK_ASSIGNED), eq(NotificationPriority.NORMAL), eq(pageable)
        )).thenReturn(mockPage);

        Page<NotificationResponse> result = notificationService.getNotifications(
                7L, 1L, false, NotificationCategory.ACADEMIC,
                NotificationType.HOMEWORK_ASSIGNED, NotificationPriority.NORMAL, pageable
        );

        assertNotNull(result);
        assertEquals(1, result.getTotalElements());
        NotificationResponse dto = result.getContent().get(0);
        assertEquals("New Homework: Mathematics", dto.title());
        assertEquals("Sarah Teacher", dto.actorName());
        assertEquals("PARENT", dto.targetRole());
        assertEquals(NotificationType.HOMEWORK_ASSIGNED, dto.notificationType());
    }

    @Test
    void getUnreadSummary_ReturnsAccurateCounts() {
        when(notificationRepository.countVisible(1L, 7L, "PARENT", NotificationPolicy.allowedTypes("PARENT"))).thenReturn(10L);
        when(notificationRepository.countUnreadVisibleByCategory(1L, 7L, "PARENT", NotificationPolicy.allowedTypes("PARENT"))).thenReturn(List.of(
                new Object[]{"ACADEMIC", 2L},
                new Object[]{"FINANCE", 1L},
                new Object[]{"ATTENDANCE", 1L}
        ));

        NotificationCountResponse response = notificationService.getUnreadSummary(7L, 1L);

        assertEquals(4L, response.unreadCount());
        assertEquals(10L, response.totalCount());
        assertEquals(2L, response.unreadByCategory().get("ACADEMIC"));
        assertEquals(1L, response.unreadByCategory().get("FINANCE"));
        assertEquals(1L, response.unreadByCategory().get("ATTENDANCE"));
    }

    @Test
    void markAsRead_UpdatesIsReadAndReadAt() {
        when(notificationRepository.findByIdAndSchoolIdAndUserId(1L, 1L, 7L))
                .thenReturn(Optional.of(sampleNotification));
        when(notificationRepository.save(any(Notification.class))).thenAnswer(inv -> inv.getArgument(0));

        NotificationResponse response = notificationService.markAsRead(1L, 7L, 1L);

        assertTrue(response.isRead());
        assertNotNull(response.readAt());
        verify(notificationRepository).save(sampleNotification);
    }

    @Test
    void markAllAsRead_ExecutesRepositoryBulkUpdate() {
        when(notificationRepository.markAllVisibleAsRead(eq(1L), eq(7L), eq("PARENT"), anySet(), any(LocalDateTime.class)))
                .thenReturn(5);

        int count = notificationService.markAllAsRead(7L, 1L);

        assertEquals(5, count);
        verify(notificationRepository).markAllVisibleAsRead(eq(1L), eq(7L), eq("PARENT"), anySet(), any(LocalDateTime.class));
    }

    @Test
    void markBatchAsRead_ExecutesBatchUpdate() {
        when(notificationRepository.markVisibleBatchAsRead(eq(1L), eq(7L), eq("PARENT"), anySet(), eq(List.of(1L, 2L)), any(LocalDateTime.class)))
                .thenReturn(2);

        int count = notificationService.markBatchAsRead(List.of(1L, 2L), 7L, 1L);

        assertEquals(2, count);
    }

    @Test
    void createNotification_DirectToUser() {
        CreateNotificationRequest request = new CreateNotificationRequest(
                7L,
                "PARENT",
                "Fee Reminder",
                "Term 2 fee is due",
                NotificationType.FEE_DUE_REMINDER,
                NotificationCategory.FINANCE,
                NotificationPriority.HIGH,
                "/finance/fees",
                "NAVIGATE",
                "FEE_INVOICE",
                501L,
                Map.of("amount", 14500)
        );

        when(userSchoolRoleRepository.existsByUserIdAndSchoolIdAndRoleAndStatusIgnoreCase(7L, 1L, UserRole.PARENT, "ACTIVE")).thenReturn(true);
        when(notificationRepository.save(any(Notification.class))).thenAnswer(inv -> {
            Notification n = inv.getArgument(0);
            n.setId(99L);
            return n;
        });

        AuthenticatedUser admin = new AuthenticatedUser(2L, 1L, UserRole.ADMIN);
        List<NotificationResponse> responses = notificationService.createNotification(request, 1L, admin);

        assertEquals(1, responses.size());
        NotificationResponse res = responses.get(0);
        assertEquals("Fee Reminder", res.title());
        assertEquals(NotificationType.FEE_DUE_REMINDER, res.notificationType());
        assertEquals(NotificationCategory.FINANCE, res.category());
        assertEquals("HIGH", res.priority().name());
    }

    @Test
    void createNotification_BroadcastToRole() {
        CreateNotificationRequest request = new CreateNotificationRequest(
                null,
                "PARENT",
                "Exam Schedule Published",
                "The exam schedule is available",
                NotificationType.EXAM_SCHEDULE_PUBLISHED,
                NotificationCategory.ACADEMIC,
                NotificationPriority.HIGH,
                "/app/student-portal-exams",
                "NAVIGATE",
                "EXAM_SCHEDULE",
                202L,
                Map.of()
        );

        User p1 = new User();
        p1.setId(7L);
        UserSchoolRole role1 = new UserSchoolRole();
        role1.setUser(p1);

        User p2 = new User();
        p2.setId(10L);
        UserSchoolRole role2 = new UserSchoolRole();
        role2.setUser(p2);

        when(userSchoolRoleRepository.findBySchoolIdAndRoleAndStatusIgnoreCase(1L, UserRole.PARENT, "ACTIVE"))
                .thenReturn(List.of(role1, role2));

        when(notificationRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        AuthenticatedUser admin = new AuthenticatedUser(2L, 1L, UserRole.ADMIN);
        List<NotificationResponse> responses = notificationService.createNotification(request, 1L, admin);

        assertEquals(2, responses.size());
        verify(notificationRepository).saveAll(anyList());
    }

    @Test
    void adminCannotRequestAnotherPersonaInboxOrReceiveDispatch() {
        AuthenticatedUser admin = new AuthenticatedUser(7L, 1L, UserRole.ADMIN);
        AuthContextHolder.set(admin);
        assertTrue(notificationService.getNotifications(7L, 1L, "PARENT", null, null, null,
                null, PageRequest.of(0, 20)).isEmpty());
        assertEquals(0L, notificationService.getUnreadSummary(7L, 1L, "PARENT").unreadCount());
        assertThrows(com.school.erp.exception.ForbiddenException.class, () -> notificationService.createNotification(
                new CreateNotificationRequest(null, "ADMIN", "Test", "Test", NotificationType.FEE_DUE_REMINDER,
                        null, null, null, null, null, null, Map.of()), 1L, admin));
        notificationService.notifySchoolAdmins(1L, NotificationType.STUDENT_LEAVE_REQUESTED,
                NotificationPriority.NORMAL, "Leave", "Request", "/app/leave", "STUDENT_LEAVE", 1L, Map.of());
        verifyNoInteractions(notificationRepository, fcmPushService);
    }

    @Test
    void blockedFamilyAndStaffEventsNeverReachPersistenceOrPush() {
        Student student = new Student();
        student.setId(1L);
        student.setUserId(7L);
        notificationService.notifyStudentAndParents(1L, student, NotificationType.BOOK_ISSUED, null,
                "Book", "Issued", "/library", "Open", "BOOK", "1", Map.of());
        Staff staff = new Staff();
        staff.setUserId(7L);
        notificationService.notifyStaffMember(1L, staff, NotificationType.HOMEWORK_SUBMITTED, null,
                "Homework", "Submitted", "/homework", "HOMEWORK", 1L, Map.of());
        verifyNoInteractions(notificationRepository, fcmPushService);
    }

    @Test
    void attendanceTargetsOnlyTheStaffMembersOwnPersona() {
        when(userRoleMappingRepository.findBySchoolIdAndUserIdAndIsActiveTrue(1L, 7L))
                .thenReturn(List.of(mapping("role_custom", RoleArchetype.STAFF), mapping("admin", RoleArchetype.SCHOOL_ADMIN)));
        when(notificationRepository.saveAll(anyList())).thenAnswer(invocation -> invocation.getArgument(0));
        Staff staff = new Staff();
        staff.setUserId(7L);
        notificationService.notifyStaffMember(1L, staff, NotificationType.STAFF_ATTENDANCE_UPDATED,
                NotificationPriority.NORMAL, "Attendance", "Marked present", "/app/hr/my-attendance",
                "STAFF_ATTENDANCE", 9L, Map.of());
        verify(fcmPushService).sendPushNotifications(argThat(items -> items.size() == 1
                && items.get(0).getUserId().equals(7L) && items.get(0).getTargetRole().equals("STAFF")));
    }

    @Test
    void leaveApprovalTargetsAssignedCustomRoleWithEditPermission() {
        SchoolClass schoolClass = new SchoolClass();
        schoolClass.setId(3L);
        Student student = new Student();
        student.setSchoolClass(schoolClass);
        student.setSectionId(4L);

        when(userAssignmentRepository.findBySchoolIdAndAssignmentTypeAndIsActiveTrue(1L, "class_teacher"))
                .thenReturn(List.of(classAssignment(7L, 4L), classAssignment(8L, 4L), classAssignment(9L, 5L)));
        when(authorizationService.hasPermission(1L, 7L, "leave_management.student_leaves.edit")).thenReturn(true);
        when(userRoleMappingRepository.findBySchoolIdAndUserIdAndIsActiveTrue(1L, 7L))
                .thenReturn(List.of(mapping("role_custom", RoleArchetype.STAFF)));
        when(notificationRepository.saveAll(anyList())).thenAnswer(invocation -> invocation.getArgument(0));

        notificationService.notifyClassTeachersOfStudent(1L, student, NotificationType.STUDENT_LEAVE_REQUESTED,
                NotificationPriority.HIGH, "Leave", "Pending", "/app/leave", "STUDENT_LEAVE", 10L, Map.of());

        verify(fcmPushService).sendPushNotifications(argThat(items -> items.size() == 1
                && items.get(0).getUserId().equals(7L) && items.get(0).getTargetRole().equals("STAFF")));
        verify(authorizationService, never()).hasPermission(eq(1L), eq(9L), anyString());
    }

    @Test
    void mobilePushOnlyUsesDeviceTokenRegisteredForTheRecipientsRole() {
        NotificationDeviceTokenRepository tokens = mock(NotificationDeviceTokenRepository.class);
        FcmPushService sender = spy(new FcmPushService(tokens));
        ReflectionTestUtils.setField(sender, "firebaseReady", true);

        NotificationDeviceToken parentDevice = NotificationDeviceToken.builder()
                .schoolId(1L).userId(7L).targetRole("PARENT").token("parent-device").build();
        NotificationDeviceToken adminDevice = NotificationDeviceToken.builder()
                .schoolId(1L).userId(7L).targetRole("ADMIN").token("admin-device").build();
        when(tokens.findBySchoolIdAndUserIdInAndActiveTrue(eq(1L), anySet()))
                .thenReturn(List.of(parentDevice, adminDevice));
        doNothing().when(sender).sendSinglePush(any(), any());

        sender.sendPushNotifications(List.of(sampleNotification, Notification.builder()
                .schoolId(1L).userId(7L).targetRole("ADMIN").notificationType(NotificationType.FEE_PAYMENT_SUCCESS)
                .build()));

        verify(sender).sendSinglePush(sampleNotification, parentDevice);
        verify(sender, never()).sendSinglePush(any(), eq(adminDevice));
    }

    private static UserRoleMapping mapping(String id, RoleArchetype archetype) {
        Role role = new Role();
        role.setId(id);
        role.setArchetype(archetype);
        UserRoleMapping mapping = new UserRoleMapping();
        mapping.setRole(role);
        return mapping;
    }

    private static UserAssignment classAssignment(Long userId, Long sectionId) {
        User user = new User();
        user.setId(userId);
        UserAssignment assignment = new UserAssignment();
        assignment.setUser(user);
        assignment.setClassId(3L);
        assignment.setSectionId(sectionId);
        return assignment;
    }
}
