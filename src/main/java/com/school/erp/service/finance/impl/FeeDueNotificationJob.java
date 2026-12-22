package com.school.erp.service.finance.impl;

import com.school.erp.entity.finance.FeeDue;
import com.school.erp.entity.notification.NotificationType;
import com.school.erp.repository.finance.FeeDueRepository;
import com.school.erp.service.notification.NotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

@Component
@RequiredArgsConstructor
@Slf4j
public class FeeDueNotificationJob {
    private static final String TIME_ZONE = "Asia/Kolkata";
    private static final Set<String> OPEN_STATUSES = Set.of(
            "PENDING", "UNPAID", "PARTIAL", "PARTIALLY_PAID", "OVERDUE");

    private final FeeDueRepository feeDueRepository;
    private final NotificationService notificationService;
    private final TransactionTemplate transactionTemplate;

    @Scheduled(cron = "${app.notifications.fees.cron:0 0 8-20 * * *}", zone = TIME_ZONE)
    public void remindFamilies() {
        sendForDate(LocalDate.now(ZoneId.of(TIME_ZONE)));
    }

    void sendForDate(LocalDate today) {
        LocalDate yesterday = today.minusDays(1);
        long afterId = 0;
        while (true) {
            List<Long> ids = feeDueRepository.findFeeNotificationCandidates(today, yesterday, afterId,
                    PageRequest.of(0, 200));
            if (ids.isEmpty()) {
                return;
            }
            for (Long id : ids) {
                try {
                    transactionTemplate.executeWithoutResult(status -> {
                        for (FeeDue due : feeDueRepository.lockByIds(List.of(id))) {
                            sendIfOutstanding(due, today, yesterday);
                        }
                    });
                } catch (RuntimeException ex) {
                    log.warn("Could not send scheduled notification for fee due {}", id, ex);
                }
            }
            afterId = ids.get(ids.size() - 1);
        }
    }

    private void sendIfOutstanding(FeeDue due, LocalDate today, LocalDate yesterday) {
        BigDecimal balance = due.getAmount().subtract(zeroIfNull(due.getPaidAmount()))
                .subtract(zeroIfNull(due.getDiscountAmount()));
        if (!OPEN_STATUSES.contains(due.getStatus()) || balance.signum() <= 0) {
            return;
        }

        LocalDate dueDate = due.getDueDate();
        if (today.equals(dueDate) && !dueDate.equals(due.getDueReminderForDate())) {
            notificationService.notifyScheduledFee(due.getSchool().getId(), due.getStudent(),
                    NotificationType.FEE_DUE_REMINDER, "Fee due today",
                    due.getTitle() + " is due today. Outstanding balance is ₹" + balance.toPlainString() + ".", due.getId());
            due.setDueReminderForDate(dueDate);
        } else if (yesterday.equals(dueDate) && !dueDate.equals(due.getOverdueAlertForDate())) {
            notificationService.notifyScheduledFee(due.getSchool().getId(), due.getStudent(),
                    NotificationType.FEE_OVERDUE_ALERT, "Fee overdue",
                    due.getTitle() + " was due on " + dueDate + ". Outstanding balance is ₹" + balance.toPlainString() + ".", due.getId());
            due.setOverdueAlertForDate(dueDate);
        }
    }

    private BigDecimal zeroIfNull(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
