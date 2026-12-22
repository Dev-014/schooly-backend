package com.school.erp.repository.notification;

import com.school.erp.entity.notification.Notification;
import com.school.erp.entity.notification.NotificationCategory;
import com.school.erp.entity.notification.NotificationPriority;
import com.school.erp.entity.notification.NotificationType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
public interface NotificationRepository extends JpaRepository<Notification, Long> {

    Optional<Notification> findByIdAndSchoolIdAndUserId(Long id, Long schoolId, Long userId);

    String VISIBLE = """
        n.schoolId = :schoolId AND n.userId = :userId
        AND n.targetRole = :targetRole AND n.notificationType IN :allowedTypes
        """;

    @Query("SELECT n FROM Notification n WHERE " + VISIBLE + """
          AND (:isRead IS NULL OR n.isRead = :isRead)
          AND (:category IS NULL OR n.category = :category)
          AND (:notificationType IS NULL OR n.notificationType = :notificationType)
          AND (:priority IS NULL OR n.priority = :priority)
        ORDER BY n.createdAt DESC, n.id DESC
        """)
    Page<Notification> filterVisible(
            Long schoolId, Long userId, String targetRole,
            Set<NotificationType> allowedTypes, Boolean isRead,
            NotificationCategory category, NotificationType notificationType,
            NotificationPriority priority, Pageable pageable);

    @Query("SELECT COUNT(n) FROM Notification n WHERE " + VISIBLE)
    long countVisible(Long schoolId, Long userId, String targetRole, Set<NotificationType> allowedTypes);

    @Query("SELECT n.category, COUNT(n) FROM Notification n WHERE " + VISIBLE
            + " AND n.isRead = false GROUP BY n.category")
    List<Object[]> countUnreadVisibleByCategory(
            Long schoolId, Long userId, String targetRole, Set<NotificationType> allowedTypes);

    @Modifying
    @Query("UPDATE Notification n SET n.isRead = true, n.readAt = :readAt WHERE " + VISIBLE + " AND n.isRead = false")
    int markAllVisibleAsRead(Long schoolId, Long userId, String targetRole,
            Set<NotificationType> allowedTypes, LocalDateTime readAt);

    @Modifying
    @Query("UPDATE Notification n SET n.isRead = true, n.readAt = :readAt WHERE " + VISIBLE
            + " AND n.isRead = false AND n.id IN :ids")
    int markVisibleBatchAsRead(Long schoolId, Long userId, String targetRole,
            Set<NotificationType> allowedTypes, List<Long> ids, LocalDateTime readAt);

    @Modifying
    @Query("DELETE FROM Notification n WHERE " + VISIBLE + " AND n.isRead = true")
    int deleteVisibleRead(Long schoolId, Long userId, String targetRole, Set<NotificationType> allowedTypes);
}
