package com.school.erp.service.notification;

import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Slf4j
public final class NotificationDelivery {
    private NotificationDelivery() {}

    public static void afterCommit(Runnable delivery) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            delivery.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    delivery.run();
                } catch (RuntimeException ex) {
                    log.warn("Notification delivery failed after the transaction committed", ex);
                }
            }
        });
    }
}
