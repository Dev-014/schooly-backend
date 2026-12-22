package com.school.erp.service.notification;

import com.school.erp.entity.notification.NotificationType;

import java.util.Locale;
import java.util.Set;

import static com.school.erp.entity.notification.NotificationType.*;

public final class NotificationPolicy {
    private static final Set<NotificationType> FAMILY_TYPES = Set.of(
            FEE_INVOICE_GENERATED, FEE_DUE_REMINDER, FEE_PAYMENT_SUCCESS, FEE_OVERDUE_ALERT,
            ATTENDANCE_ABSENT, ATTENDANCE_LATE,
            EXAM_SCHEDULE_PUBLISHED, EXAM_ADMIT_CARD_READY, EXAM_RESULT_PUBLISHED,
            HOMEWORK_ASSIGNED, HOMEWORK_GRADED, STUDENT_LEAVE_STATUS_UPDATED);
    private static final Set<NotificationType> STAFF_TYPES = Set.of(
            STAFF_ATTENDANCE_UPDATED, STUDENT_LEAVE_REQUESTED);

    private NotificationPolicy() {}

    public static String normalizeRole(String role) {
        return role == null ? "" : role.trim().toUpperCase(Locale.ROOT);
    }

    public static boolean isFamilyType(NotificationType type) {
        return type != null && FAMILY_TYPES.contains(type);
    }

    public static Set<NotificationType> allowedTypes(String role) {
        return switch (normalizeRole(role)) {
            case "PARENT", "STUDENT" -> FAMILY_TYPES;
            case "TEACHER", "STAFF" -> STAFF_TYPES;
            default -> Set.of();
        };
    }

    public static boolean allows(String role, NotificationType type) {
        return type != null && allowedTypes(role).contains(type);
    }

    public static boolean allowsDispatch(String role, NotificationType type) {
        return isFamilyType(type) && allows(role, type);
    }
}
