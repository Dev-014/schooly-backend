package com.school.erp.service.finance.impl;

import com.school.erp.entity.finance.FeeDue;
import com.school.erp.entity.notification.NotificationType;
import com.school.erp.entity.student.Student;
import com.school.erp.entity.superadmin.School;
import com.school.erp.repository.finance.FeeDueRepository;
import com.school.erp.service.notification.NotificationService;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class FeeDueNotificationJobTest {
    @Test
    void onlyNotifiesOutstandingDuesOncePerStage() {
        LocalDate today = LocalDate.of(2026, 12, 22);
        FeeDue todayDue = due(1L, today);
        FeeDue yesterdayDue = due(2L, today.minusDays(1));
        FeeDue paid = due(3L, today);
        paid.setPaidAmount(paid.getAmount());
        FeeDue alreadySent = due(4L, today);
        alreadySent.setDueReminderForDate(today);

        FeeDueRepository repository = mock(FeeDueRepository.class);
        NotificationService notifications = mock(NotificationService.class);
        TransactionTemplate transaction = mock(TransactionTemplate.class);
        doAnswer(call -> {
            call.<java.util.function.Consumer<org.springframework.transaction.TransactionStatus>>getArgument(0)
                    .accept(new SimpleTransactionStatus());
            return null;
        }).when(transaction).executeWithoutResult(any());
        when(repository.findFeeNotificationCandidates(eq(today), eq(today.minusDays(1)), eq(0L), any()))
                .thenReturn(List.of(1L, 2L, 3L, 4L));
        when(repository.findFeeNotificationCandidates(eq(today), eq(today.minusDays(1)), eq(4L), any()))
                .thenReturn(List.of());

        for (FeeDue due : List.of(todayDue, yesterdayDue, paid, alreadySent)) {
            when(repository.lockByIds(List.of(due.getId()))).thenReturn(List.of(due));
        }

        FeeDueNotificationJob job = new FeeDueNotificationJob(repository, notifications, transaction);
        job.sendForDate(today);
        job.sendForDate(today);

        verify(notifications).notifyScheduledFee(eq(1L), same(todayDue.getStudent()),
                eq(NotificationType.FEE_DUE_REMINDER), anyString(), contains("₹100"), eq(1L));
        verify(notifications).notifyScheduledFee(eq(1L), same(yesterdayDue.getStudent()),
                eq(NotificationType.FEE_OVERDUE_ALERT), anyString(), contains("₹100"), eq(2L));
        verifyNoMoreInteractions(notifications);
        assertEquals(today, todayDue.getDueReminderForDate());
        assertEquals(today.minusDays(1), yesterdayDue.getOverdueAlertForDate());
    }

    private FeeDue due(Long id, LocalDate date) {
        School school = new School();
        school.setId(1L);
        FeeDue due = new FeeDue();
        due.setId(id);
        due.setStudent(new Student());
        due.setSchool(school);
        due.setTitle("Tuition");
        due.setAmount(new BigDecimal("100"));
        due.setDueDate(date);
        return due;
    }
}
