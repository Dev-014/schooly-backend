package com.school.erp.service.notification.impl;

import com.school.erp.dto.notification.CreateNotificationRequest;
import com.school.erp.dto.notification.NotificationCountResponse;
import com.school.erp.dto.notification.NotificationResponse;
import com.school.erp.entity.academic.ClassTeacherAssignment;
import com.school.erp.entity.auth.User;
import com.school.erp.entity.auth.UserAssignment;
import com.school.erp.entity.auth.UserRole;
import com.school.erp.entity.auth.UserSchoolRole;
import com.school.erp.entity.auth.RoleArchetype;
import com.school.erp.entity.hr.Staff;
import com.school.erp.entity.notification.Notification;
import com.school.erp.entity.notification.NotificationCategory;
import com.school.erp.entity.notification.NotificationPriority;
import com.school.erp.entity.notification.NotificationType;
import com.school.erp.entity.student.Student;
import com.school.erp.entity.student.StudentParent;
import com.school.erp.exception.ResourceNotFoundException;
import com.school.erp.exception.ForbiddenException;
import com.school.erp.repository.academic.ClassTeacherAssignmentRepository;
import com.school.erp.repository.auth.UserAssignmentRepository;
import com.school.erp.repository.auth.UserRepository;
import com.school.erp.repository.auth.UserSchoolRoleRepository;
import com.school.erp.repository.auth.UserRoleMappingRepository;
import com.school.erp.repository.notification.NotificationRepository;
import com.school.erp.repository.student.StudentParentRepository;
import com.school.erp.repository.student.StudentRepository;
import com.school.erp.security.AuthContextHolder;
import com.school.erp.security.AuthenticatedUser;
import com.school.erp.service.notification.FcmPushService;
import com.school.erp.service.notification.NotificationService;
import com.school.erp.service.notification.NotificationPolicy;
import com.school.erp.service.notification.NotificationDelivery;
import com.school.erp.service.auth.AuthorizationService;
import com.school.erp.service.notification.NotificationSseService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class NotificationServiceImpl implements NotificationService {

    private final NotificationRepository notificationRepository;
    private final UserSchoolRoleRepository userSchoolRoleRepository;
    private final UserRepository userRepository;
    private final StudentRepository studentRepository;
    private final StudentParentRepository studentParentRepository;
    private final ClassTeacherAssignmentRepository classTeacherAssignmentRepository;
    private final UserAssignmentRepository userAssignmentRepository;
    private final FcmPushService fcmPushService;
    private final NotificationSseService notificationSseService;
    private final UserRoleMappingRepository userRoleMappingRepository;
    private final AuthorizationService authorizationService;

    private void pushSse(List<Notification> notifications) {
        if (notifications == null || notifications.isEmpty()) {
            return;
        }
        for (Notification n : notifications) {
            if (n.getUserId() != null) {
                notificationSseService.sendToUser(n.getUserId(), n.getSchoolId(), n.getTargetRole(), Map.of(
                        "id", n.getId() != null ? n.getId() : 0L,
                        "type", n.getNotificationType() != null ? n.getNotificationType().name() : "",
                        "title", n.getTitle() != null ? n.getTitle() : ""
                ));
            }
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Page<NotificationResponse> getNotifications(
            Long userId,
            Long schoolId,
            Boolean isRead,
            NotificationCategory category,
            NotificationType notificationType,
            NotificationPriority priority,
            Pageable pageable
    ) {
        return getNotifications(userId, schoolId, null, isRead, category, notificationType, priority, pageable);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<NotificationResponse> getNotifications(
            Long userId,
            Long schoolId,
            String targetRole,
            Boolean isRead,
            NotificationCategory category,
            NotificationType notificationType,
            NotificationPriority priority,
            Pageable pageable
    ) {
        String role = sessionRole(userId);
        Set<NotificationType> types = NotificationPolicy.allowedTypes(role);
        if (types.isEmpty()) {
            return Page.empty(pageable);
        }
        return notificationRepository.filterVisible(schoolId, userId, role, types, isRead, category,
                notificationType, priority, pageable).map(NotificationResponse::fromEntity);
    }

    @Override
    @Transactional(readOnly = true)
    public NotificationCountResponse getUnreadSummary(Long userId, Long schoolId) {
        return getUnreadSummary(userId, schoolId, null);
    }

    @Override
    @Transactional(readOnly = true)
    public NotificationCountResponse getUnreadSummary(Long userId, Long schoolId, String targetRole) {
        String role = sessionRole(userId);
        Set<NotificationType> types = NotificationPolicy.allowedTypes(role);
        if (types.isEmpty()) {
            return new NotificationCountResponse(0, 0, Map.of());
        }
        Map<String, Long> unreadByCategory = new HashMap<>();
        for (Object[] row : notificationRepository.countUnreadVisibleByCategory(schoolId, userId, role, types)) {
            unreadByCategory.put(row[0].toString(), (Long) row[1]);
        }
        long unreadCount = unreadByCategory.values().stream().mapToLong(Long::longValue).sum();
        return new NotificationCountResponse(unreadCount,
                notificationRepository.countVisible(schoolId, userId, role, types), unreadByCategory);
    }

    private String sessionRole(Long userId) {
        AuthenticatedUser user = AuthContextHolder.get();
        return user != null && Objects.equals(userId, user.userId()) && user.role() != null
                ? user.role().name() : "";
    }

    @Override
    @Transactional
    public NotificationResponse markAsRead(Long id, Long userId, Long schoolId) {
        Notification notification = notificationRepository.findByIdAndSchoolIdAndUserId(id, schoolId, userId)
                .filter(n -> sessionRole(userId).equals(n.getTargetRole())
                        && NotificationPolicy.allows(n.getTargetRole(), n.getNotificationType()))
                .orElseThrow(() -> new ResourceNotFoundException("Notification not found with id: " + id));

        if (!Boolean.TRUE.equals(notification.getIsRead())) {
            notification.setIsRead(true);
            notification.setReadAt(LocalDateTime.now());
            notification = notificationRepository.save(notification);
        }

        return NotificationResponse.fromEntity(notification);
    }

    @Override
    @Transactional
    public int markAllAsRead(Long userId, Long schoolId) {
        String role = sessionRole(userId);
        Set<NotificationType> types = NotificationPolicy.allowedTypes(role);
        return types.isEmpty() ? 0
                : notificationRepository.markAllVisibleAsRead(schoolId, userId, role, types, LocalDateTime.now());
    }

    @Override
    @Transactional
    public int markBatchAsRead(List<Long> ids, Long userId, Long schoolId) {
        if (ids == null || ids.isEmpty()) {
            return 0;
        }
        String role = sessionRole(userId);
        Set<NotificationType> types = NotificationPolicy.allowedTypes(role);
        return types.isEmpty() ? 0
                : notificationRepository.markVisibleBatchAsRead(schoolId, userId, role, types, ids, LocalDateTime.now());
    }

    @Override
    @Transactional
    public void deleteNotification(Long id, Long userId, Long schoolId) {
        Notification notification = notificationRepository.findByIdAndSchoolIdAndUserId(id, schoolId, userId)
                .filter(n -> sessionRole(userId).equals(n.getTargetRole())
                        && NotificationPolicy.allows(n.getTargetRole(), n.getNotificationType()))
                .orElseThrow(() -> new ResourceNotFoundException("Notification not found with id: " + id));
        notificationRepository.delete(notification);
    }

    @Override
    @Transactional
    public int clearReadNotifications(Long userId, Long schoolId) {
        String role = sessionRole(userId);
        Set<NotificationType> types = NotificationPolicy.allowedTypes(role);
        return types.isEmpty() ? 0 : notificationRepository.deleteVisibleRead(schoolId, userId, role, types);
    }

    @Override
    @Transactional
    public List<NotificationResponse> createNotification(
            CreateNotificationRequest request,
            Long schoolId,
            AuthenticatedUser currentUser
    ) {
        if (!NotificationPolicy.allowsDispatch(request.targetRole(), request.notificationType())) {
            throw new ForbiddenException("This notification type or recipient is outside the school notification policy.");
        }
        if (request.userId() != null && !userSchoolRoleRepository.existsByUserIdAndSchoolIdAndRoleAndStatusIgnoreCase(
                request.userId(), schoolId, UserRole.valueOf(NotificationPolicy.normalizeRole(request.targetRole())), "ACTIVE")) {
            throw new ForbiddenException("Choose an active recipient in this school and role.");
        }
        NotificationCategory resolvedCategory = resolveCategoryFromType(request.notificationType());

        NotificationPriority resolvedPriority = request.priority() != null
                ? request.priority()
                : NotificationPriority.NORMAL;

        Long actorId = currentUser != null ? currentUser.userId() : null;
        String actorRole = currentUser != null && currentUser.role() != null ? currentUser.role().name() : "SYSTEM";
        String actorName = resolveActorName(actorId, actorRole);

        // Case 1: Targeted to a single user
        if (request.userId() != null) {
            Notification saved = sendDirectNotification(
                    schoolId,
                    request.userId(),
                    request.targetRole(),
                    request.notificationType(),
                    resolvedCategory,
                    resolvedPriority,
                    request.title(),
                    request.message(),
                    actorId,
                    actorRole,
                    actorName,
                    request.actionUrl(),
                    request.actionType(),
                    request.entityType(),
                    request.entityId(),
                    request.metadata()
            );
            return List.of(NotificationResponse.fromEntity(saved));
        }

        // Case 2: Broadcast to all active users with targetRole in school
        List<Notification> created = broadcastToRole(
                schoolId,
                request.targetRole(),
                request.notificationType(),
                resolvedCategory,
                resolvedPriority,
                request.title(),
                request.message(),
                actorId,
                actorRole,
                actorName,
                request.actionUrl(),
                request.actionType(),
                request.entityType(),
                request.entityId(),
                request.metadata()
        );

        return created.stream()
                .map(NotificationResponse::fromEntity)
                .collect(Collectors.toList());
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Notification sendDirectNotification(
            Long schoolId,
            Long recipientUserId,
            String targetRole,
            NotificationType notificationType,
            NotificationCategory category,
            NotificationPriority priority,
            String title,
            String message,
            Long actorId,
            String actorRole,
            String actorName,
            String actionUrl,
            String actionType,
            String entityType,
            Long entityId,
            Map<String, Object> metadata
    ) {
        if (schoolId == null || recipientUserId == null
                || !NotificationPolicy.allowsDispatch(targetRole, notificationType)) {
            return null;
        }
        ActorContext actor = resolveActorContext(actorId, actorRole, actorName);
        Notification notification = Notification.builder()
                .schoolId(schoolId)
                .userId(recipientUserId)
                .targetRole(NotificationPolicy.normalizeRole(targetRole))
                .title(title)
                .message(message)
                .notificationType(notificationType)
                .category(category != null ? category : resolveCategoryFromType(notificationType))
                .priority(priority != null ? priority : NotificationPriority.NORMAL)
                .isRead(false)
                .actorId(actor.actorId())
                .actorRole(actor.actorRole())
                .actorName(actor.actorName())
                .actionUrl(actionUrl)
                .actionType(actionType != null ? actionType : "NAVIGATE")
                .entityType(entityType)
                .entityId(entityId)
                .metadata(metadata != null ? new HashMap<>(metadata) : new HashMap<>())
                .build();

        Notification saved = notificationRepository.save(notification);
        deliverAfterCommit(List.of(saved));
        log.info("Dispatched notification [{}] to user [{}] ({}) for school [{}]",
                notificationType, recipientUserId, notification.getTargetRole(), schoolId);
        return saved;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public List<Notification> broadcastToRole(
            Long schoolId,
            String targetRole,
            NotificationType notificationType,
            NotificationCategory category,
            NotificationPriority priority,
            String title,
            String message,
            Long actorId,
            String actorRole,
            String actorName,
            String actionUrl,
            String actionType,
            String entityType,
            Long entityId,
            Map<String, Object> metadata
    ) {
        if (!NotificationPolicy.allowsDispatch(targetRole, notificationType)) {
            return List.of();
        }
        String roleStr = NotificationPolicy.normalizeRole(targetRole);
        List<UserSchoolRole> activeSchoolRoles = userSchoolRoleRepository
                .findBySchoolIdAndRoleAndStatusIgnoreCase(schoolId, UserRole.valueOf(roleStr), "ACTIVE");

        Set<Long> userIds = activeSchoolRoles.stream()
                .filter(usr -> usr.getUser() != null && usr.getUser().getId() != null)
                .map(usr -> usr.getUser().getId())
                .collect(Collectors.toSet());

        if (userIds.isEmpty()) {
            log.debug("No active users found for role [{}] in school [{}], skipping broadcast", roleStr, schoolId);
            return Collections.emptyList();
        }

        ActorContext actor = resolveActorContext(actorId, actorRole, actorName);
        NotificationCategory cat = category != null ? category : resolveCategoryFromType(notificationType);
        NotificationPriority prio = priority != null ? priority : NotificationPriority.NORMAL;

        List<Notification> toSave = userIds.stream()
                .map(uid -> Notification.builder()
                        .schoolId(schoolId)
                        .userId(uid)
                        .targetRole(roleStr)
                        .title(title)
                        .message(message)
                        .notificationType(notificationType)
                        .category(cat)
                        .priority(prio)
                        .isRead(false)
                        .actorId(actor.actorId())
                        .actorRole(actor.actorRole())
                        .actorName(actor.actorName())
                        .actionUrl(actionUrl)
                        .actionType(actionType != null ? actionType : "NAVIGATE")
                        .entityType(entityType)
                        .entityId(entityId)
                        .metadata(metadata != null ? new HashMap<>(metadata) : new HashMap<>())
                        .build())
                .collect(Collectors.toList());

        List<Notification> saved = notificationRepository.saveAll(toSave);
        deliverAfterCommit(saved);
        log.info("Broadcasted notification [{}] to {} users in role [{}] for school [{}]",
                notificationType, saved.size(), roleStr, schoolId);
        return saved;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void notifyScheduledFee(Long schoolId, Student student, NotificationType type, String title,
            String message, Long feeDueId) {
        if (type != NotificationType.FEE_DUE_REMINDER && type != NotificationType.FEE_OVERDUE_ALERT) {
            throw new IllegalArgumentException("Expected a scheduled fee notification type.");
        }
        saveFamilyNotifications(schoolId, student, type, NotificationPriority.NORMAL,
                title, message, title, message, "/app/student-fees", "FEE_DUE", feeDueId, Map.of());
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void notifyStudentAndParents(
            Long schoolId,
            Student student,
            NotificationType notificationType,
            NotificationPriority priority,
            String studentTitle,
            String studentMessage,
            String parentTitle,
            String parentMessage,
            String actionUrl,
            String entityType,
            Long entityId,
            Map<String, Object> metadata
    ) {
        try {
            saveFamilyNotifications(schoolId, student, notificationType, priority, studentTitle, studentMessage,
                    parentTitle, parentMessage, actionUrl, entityType, entityId, metadata);
        } catch (RuntimeException ex) {
            log.warn("Could not notify student and parents for {}", student == null ? null : student.getId(), ex);
        }
    }

    private void saveFamilyNotifications(Long schoolId, Student student, NotificationType notificationType,
            NotificationPriority priority, String studentTitle, String studentMessage, String parentTitle,
            String parentMessage, String actionUrl, String entityType, Long entityId, Map<String, Object> metadata) {
        if (schoolId == null || student == null || !NotificationPolicy.isFamilyType(notificationType)) {
            return;
        }
        ActorContext actor = resolveActorContext(null, null, null);
        NotificationCategory category = resolveCategoryFromType(notificationType);
        NotificationPriority prio = priority != null ? priority : NotificationPriority.NORMAL;
        List<Notification> toSave = new ArrayList<>();
        Map<String, Object> studentMetadata = metadata == null ? new HashMap<>() : new HashMap<>(metadata);
        if (student.getId() != null) {
            studentMetadata.put("studentId", student.getId());
        }

        // 1. Notify Student if userId is linked
        if (student.getUserId() != null && studentTitle != null && studentMessage != null) {
            toSave.add(Notification.builder()
                    .schoolId(schoolId)
                    .userId(student.getUserId())
                    .targetRole("STUDENT")
                    .title(studentTitle)
                    .message(studentMessage)
                    .notificationType(notificationType)
                    .category(category)
                    .priority(prio)
                    .isRead(false)
                    .actorId(actor.actorId())
                    .actorRole(actor.actorRole())
                    .actorName(actor.actorName())
                    .actionUrl(actionUrl)
                    .actionType("NAVIGATE")
                    .entityType(entityType)
                    .entityId(entityId)
                    .metadata(new HashMap<>(studentMetadata))
                    .build());
        }

        // 2. Notify Parents linked to Student
        if (parentTitle != null && parentMessage != null) {
            Set<Long> parentUserIds = resolveParentUserIdsForStudent(student);
            for (Long parentUserId : parentUserIds) {
                toSave.add(Notification.builder()
                        .schoolId(schoolId)
                        .userId(parentUserId)
                        .targetRole("PARENT")
                        .title(parentTitle)
                        .message(parentMessage)
                        .notificationType(notificationType)
                        .category(category)
                        .priority(prio)
                        .isRead(false)
                        .actorId(actor.actorId())
                        .actorRole(actor.actorRole())
                        .actorName(actor.actorName())
                        .actionUrl(actionUrl)
                        .actionType("NAVIGATE")
                        .entityType(entityType)
                        .entityId(entityId)
                        .metadata(new HashMap<>(studentMetadata))
                        .build());
            }
        }

        if (!toSave.isEmpty()) {
            persistAndDeliver(toSave);
        }
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void notifyClassAndSection(
            Long schoolId,
            Long classId,
            Long sectionId,
            boolean includeStudents,
            boolean includeParents,
            boolean includeTeachers,
            NotificationType notificationType,
            NotificationPriority priority,
            String title,
            String message,
            String actionUrl,
            String entityType,
            Long entityId,
            Map<String, Object> metadata
    ) {
        if (schoolId == null || classId == null || !NotificationPolicy.isFamilyType(notificationType)) {
            return;
        }
        try {
            ActorContext actor = resolveActorContext(null, null, null);
            NotificationCategory category = resolveCategoryFromType(notificationType);
            NotificationPriority prio = priority != null ? priority : NotificationPriority.NORMAL;

            List<Student> students = (sectionId != null)
                    ? studentRepository.findBySchoolIdAndSchoolClassIdAndSectionId(schoolId, classId, sectionId)
                    : studentRepository.findBySchoolIdAndSchoolClassId(schoolId, classId);

            List<Notification> toSave = new ArrayList<>();

            if (includeStudents) {
                Set<Long> studentUserIds = new LinkedHashSet<>();
                for (Student student : students) {
                    if (student.getUserId() != null) {
                        studentUserIds.add(student.getUserId());
                    }
                }
                for (Long uid : studentUserIds) {
                    toSave.add(buildNotification(schoolId, uid, "STUDENT", notificationType, category, prio,
                            title, message, actor, actionUrl, entityType, entityId, metadata));
                }
            }

            if (includeParents && !students.isEmpty()) {
                List<Long> studentIds = students.stream().map(Student::getId).filter(Objects::nonNull).toList();
                Set<Long> parentUserIds = new LinkedHashSet<>();
                if (!studentIds.isEmpty()) {
                    studentParentRepository.findByIdStudentIdIn(studentIds).forEach(sp -> {
                        if (sp.getParentUser() != null && sp.getParentUser().getId() != null) {
                            parentUserIds.add(sp.getParentUser().getId());
                        } else if (sp.getId() != null && sp.getId().getParentUserId() != null) {
                            parentUserIds.add(sp.getId().getParentUserId());
                        }
                    });
                }
                for (Long pid : parentUserIds) {
                    toSave.add(buildNotification(schoolId, pid, "PARENT", notificationType, category, prio,
                            title, message, actor, actionUrl, entityType, entityId, metadata));
                }
            }

            if (!toSave.isEmpty()) {
                persistAndDeliver(toSave);
            }
        } catch (Exception e) {
            log.warn("Failed to notify class/section classId={} sectionId={}: {}", classId, sectionId, e.getMessage());
        }
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void notifyClassTeachersOfStudent(
            Long schoolId,
            Student student,
            NotificationType notificationType,
            NotificationPriority priority,
            String title,
            String message,
            String actionUrl,
            String entityType,
            Long entityId,
            Map<String, Object> metadata
    ) {
        if (schoolId == null || student == null || student.getSchoolClass() == null
                || notificationType != NotificationType.STUDENT_LEAVE_REQUESTED) {
            return;
        }
        try {
            Long classId = student.getSchoolClass().getId();
            Long sectionId = student.getSectionId();
            Set<Long> teacherUserIds = resolveClassTeacherUserIds(schoolId, classId, sectionId, student.getAcademicYearId());
            if (teacherUserIds.isEmpty()) {
                return;
            }
            ActorContext actor = resolveActorContext(null, null, null);
            NotificationCategory category = resolveCategoryFromType(notificationType);
            NotificationPriority prio = priority != null ? priority : NotificationPriority.NORMAL;

            List<Notification> toSave = teacherUserIds.stream()
                    .filter(uid -> authorizationService.hasPermission(schoolId, uid, "leave_management.student_leaves.edit"))
                    .flatMap(uid -> resolveStaffRoles(schoolId, uid).stream()
                            .map(role -> buildNotification(schoolId, uid, role, notificationType, category, prio,
                                    title, message, actor, actionUrl, entityType, entityId, metadata)))
                    .toList();
            persistAndDeliver(toSave);
        } catch (Exception e) {
            log.warn("Failed to notify class teachers for studentId={}: {}", student.getId(), e.getMessage());
        }
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void notifyStaffMember(
            Long schoolId,
            Staff staff,
            NotificationType notificationType,
            NotificationPriority priority,
            String title,
            String message,
            String actionUrl,
            String entityType,
            Long entityId,
            Map<String, Object> metadata
    ) {
        if (schoolId == null || staff == null || staff.getUserId() == null
                || notificationType != NotificationType.STAFF_ATTENDANCE_UPDATED) {
            return;
        }
        ActorContext actor = resolveActorContext(null, null, null);
        List<Notification> notifications = resolveStaffRoles(schoolId, staff.getUserId()).stream()
                .map(role -> buildNotification(schoolId, staff.getUserId(), role, notificationType,
                        NotificationCategory.ATTENDANCE, priority, title, message, actor,
                        actionUrl, entityType, entityId, metadata))
                .toList();
        persistAndDeliver(notifications);
    }

    @Override
    public void notifySchoolAdmins(Long schoolId, NotificationType notificationType, NotificationPriority priority,
            String title, String message, String actionUrl, String entityType, Long entityId,
            Map<String, Object> metadata) {
        // School administrators use the module work queues.
    }

    private Set<Long> resolveParentUserIdsForStudent(Student student) {
        Set<Long> parentUserIds = new LinkedHashSet<>();
        if (student == null || student.getId() == null) {
            return parentUserIds;
        }
        List<StudentParent> studentParents = studentParentRepository.findByIdStudentId(student.getId());
        for (StudentParent sp : studentParents) {
            if (sp.getParentUser() != null && sp.getParentUser().getId() != null) {
                parentUserIds.add(sp.getParentUser().getId());
            } else if (sp.getId() != null && sp.getId().getParentUserId() != null) {
                parentUserIds.add(sp.getId().getParentUserId());
            }
        }
        return parentUserIds;
    }

    private Set<Long> resolveClassTeacherUserIds(Long schoolId, Long classId, Long sectionId, Long academicYearId) {
        Set<Long> teacherUserIds = new LinkedHashSet<>();
        if (schoolId == null || classId == null) {
            return teacherUserIds;
        }
        List<ClassTeacherAssignment> ctaList = classTeacherAssignmentRepository.findBySchoolIdAndStatus(schoolId, "ACTIVE");
        for (ClassTeacherAssignment cta : ctaList) {
            if (cta.getSchoolClass() != null && classId.equals(cta.getSchoolClass().getId())
                    && (academicYearId == null || (cta.getAcademicYear() != null
                            && academicYearId.equals(cta.getAcademicYear().getId())))) {
                boolean sectionMatches = cta.getSection() == null
                        || sectionId.equals(cta.getSection().getId());
                if (sectionMatches && cta.getStaff() != null && cta.getStaff().getUserId() != null) {
                    teacherUserIds.add(cta.getStaff().getUserId());
                }
            }
        }
        LocalDateTime now = LocalDateTime.now();
        for (UserAssignment assignment : userAssignmentRepository
                .findBySchoolIdAndAssignmentTypeAndIsActiveTrue(schoolId, "class_teacher")) {
            if (classId.equals(assignment.getClassId())
                    && (academicYearId == null || academicYearId.equals(assignment.getAcademicSessionId()))
                    && (assignment.getSectionId() == null || assignment.getSectionId().equals(sectionId))
                    && (assignment.getEffectiveFrom() == null || !assignment.getEffectiveFrom().isAfter(now))
                    && (assignment.getEffectiveTo() == null || !assignment.getEffectiveTo().isBefore(now))
                    && assignment.getUser() != null) {
                teacherUserIds.add(assignment.getUser().getId());
            }
        }
        return teacherUserIds;
    }

    private Set<String> resolveStaffRoles(Long schoolId, Long userId) {
        var mappings = userRoleMappingRepository.findBySchoolIdAndUserIdAndIsActiveTrue(schoolId, userId);
        if (!mappings.isEmpty()) {
            return mappings.stream().map(mapping -> mapping.getRole())
                    .filter(role -> role != null && role.isActive() && role.getArchetype() == RoleArchetype.STAFF)
                    .map(role -> role.getId().toLowerCase(Locale.ROOT).contains("teacher")
                            || "teacher".equalsIgnoreCase(role.getName()) ? "TEACHER" : "STAFF")
                    .collect(Collectors.toSet());
        }
        return userSchoolRoleRepository.findByUserIdAndSchoolId(userId, schoolId).stream()
                .filter(role -> "ACTIVE".equalsIgnoreCase(role.getStatus()))
                .map(role -> role.getRole())
                .filter(role -> role == UserRole.TEACHER || role == UserRole.STAFF)
                .map(UserRole::name)
                .collect(Collectors.toSet());
    }

    private void persistAndDeliver(List<Notification> notifications) {
        if (!notifications.isEmpty()) {
            deliverAfterCommit(notificationRepository.saveAll(notifications));
        }
    }

    private void deliverAfterCommit(List<Notification> saved) {
        NotificationDelivery.afterCommit(() -> {
            fcmPushService.sendPushNotifications(saved);
            pushSse(saved);
        });
    }

    private Notification buildNotification(
            Long schoolId,
            Long userId,
            String targetRole,
            NotificationType type,
            NotificationCategory category,
            NotificationPriority priority,
            String title,
            String message,
            ActorContext actor,
            String actionUrl,
            String entityType,
            Long entityId,
            Map<String, Object> metadata
    ) {
        return Notification.builder()
                .schoolId(schoolId)
                .userId(userId)
                .targetRole(targetRole)
                .title(title)
                .message(message)
                .notificationType(type)
                .category(category)
                .priority(priority)
                .isRead(false)
                .actorId(actor.actorId())
                .actorRole(actor.actorRole())
                .actorName(actor.actorName())
                .actionUrl(actionUrl)
                .actionType("NAVIGATE")
                .entityType(entityType)
                .entityId(entityId)
                .metadata(metadata != null ? new HashMap<>(metadata) : new HashMap<>())
                .build();
    }

    private record ActorContext(Long actorId, String actorRole, String actorName) {}

    private ActorContext resolveActorContext(Long explicitActorId, String explicitActorRole, String explicitActorName) {
        Long actorId = explicitActorId;
        String actorRole = explicitActorRole;
        AuthenticatedUser currentUser = AuthContextHolder.get();
        if (actorId == null && currentUser != null) {
            actorId = currentUser.userId();
        }
        if ((actorRole == null || actorRole.isBlank()) && currentUser != null && currentUser.role() != null) {
            actorRole = currentUser.role().name();
        }
        if (actorRole == null || actorRole.isBlank()) {
            actorRole = "SYSTEM";
        }
        String actorName = (explicitActorName != null && !explicitActorName.isBlank())
                ? explicitActorName
                : resolveActorName(actorId, actorRole);
        return new ActorContext(actorId, actorRole, actorName);
    }

    private NotificationCategory resolveCategoryFromType(NotificationType type) {
        if (type == null) {
            return NotificationCategory.GENERAL;
        }
        return switch (type) {
            case HOMEWORK_ASSIGNED, HOMEWORK_SUBMITTED, HOMEWORK_GRADED,
                 EXAM_SCHEDULE_PUBLISHED, EXAM_ADMIT_CARD_READY, EXAM_RESULT_PUBLISHED,
                 EXAM_MARKS_ENTERED, TEACHER_REMARK_ADDED -> NotificationCategory.ACADEMIC;
            case STAFF_ATTENDANCE_UPDATED, ATTENDANCE_PRESENT, ATTENDANCE_ABSENT, ATTENDANCE_LATE, ATTENDANCE_LOW_WARNING -> NotificationCategory.ATTENDANCE;
            case LEAVE_REQUESTED, LEAVE_STATUS_UPDATED,
                 STUDENT_LEAVE_REQUESTED, STUDENT_LEAVE_STATUS_UPDATED -> NotificationCategory.LEAVES;
            case FEE_INVOICE_GENERATED, FEE_DUE_REMINDER, FEE_PAYMENT_SUCCESS,
                 FEE_OVERDUE_ALERT, FEE_DISCOUNT_APPLIED -> NotificationCategory.FINANCE;
            case PAYROLL_GENERATED,
                 PAYROLL_PAID, STAFF_TASK_ASSIGNED, STAFF_TASK_UPDATED -> NotificationCategory.HR;
            case ONLINE_ADMISSION_SUBMITTED, ONLINE_ADMISSION_STATUS_UPDATED,
                 ADMISSION_ENQUIRY_CREATED, VISITOR_CHECKED_IN, GATE_PASS_ISSUED,
                 PARCEL_RECEIVED, PARCEL_COLLECTED, COMPLAINT_FILED, COMPLAINT_RESOLVED -> NotificationCategory.FRONTOFFICE;
            case BOOK_ISSUED, BOOK_RETURNED, BOOK_DUE_REMINDER, BOOK_OVERDUE_ALERT -> NotificationCategory.LIBRARY;
            case CIRCULAR_ANNOUNCEMENT, EMERGENCY_ALERT -> NotificationCategory.COMMUNICATION;
            case SUPPORT_TICKET_CREATED, SUPPORT_TICKET_UPDATED, SYSTEM_NOTIFICATION -> NotificationCategory.SYSTEM;
        };
    }

    private String resolveActorName(Long actorId, String defaultRole) {
        if (actorId == null) {
            return "System Notification";
        }
        return userRepository.findById(actorId)
                .map(User::getName)
                .filter(name -> name != null && !name.isBlank())
                .orElse(defaultRole);
    }
}
