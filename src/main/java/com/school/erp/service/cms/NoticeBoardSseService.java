package com.school.erp.service.cms;

import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Push-based SSE broadcaster for Digital Notice Board kiosks.
 * Eliminates server polling: TV/kiosk screens hold a single lightweight SSE connection
 * and only re-fetch the aggregated snapshot when CMS content actually changes.
 */
@Slf4j
@Service
public class NoticeBoardSseService {

    private static final long SSE_TIMEOUT_MS = 30 * 60 * 1000L; // 30 minutes
    private static final int MAX_EMITTERS_PER_SCHOOL = 10;

    private final Map<Long, List<SseEmitter>> emittersBySchool = new ConcurrentHashMap<>();

    public SseEmitter subscribe(Long schoolId) {
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        List<SseEmitter> list = emittersBySchool.computeIfAbsent(schoolId, k -> new CopyOnWriteArrayList<>());
        while (list.size() >= MAX_EMITTERS_PER_SCHOOL) {
            SseEmitter oldest = list.remove(0);
            completeQuietly(oldest);
        }
        list.add(emitter);

        Runnable removeEmitter = () -> remove(schoolId, emitter);
        emitter.onCompletion(removeEmitter);
        emitter.onTimeout(removeEmitter);
        emitter.onError(ex -> removeEmitter.run());

        try {
            emitter.send(SseEmitter.event()
                    .name("connected")
                    .data(Map.of("schoolId", schoolId, "timestamp", Instant.now().toString())));
        } catch (Exception ex) {
            removeEmitter.run();
            completeQuietly(emitter);
        }
        return emitter;
    }

    /**
     * Broadcasts a change notification to all kiosks subscribed to the school,
     * waiting until the surrounding DB transaction commits so clients never read stale data.
     */
    public void notifyUpdatedAfterCommit(Long schoolId, String reason) {
        if (schoolId == null) {
            return;
        }
        Runnable task = () -> broadcast(schoolId, reason);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    task.run();
                }
            });
        } else {
            task.run();
        }
    }

    public void broadcast(Long schoolId, String reason) {
        List<SseEmitter> emitters = emittersBySchool.get(schoolId);
        if (emitters == null || emitters.isEmpty()) {
            return;
        }
        Map<String, Object> payload = Map.of(
                "reason", reason != null ? reason : "content_updated",
                "timestamp", Instant.now().toString()
        );
        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event().name("notice-board-updated").data(payload));
            } catch (Exception ex) {
                remove(schoolId, emitter);
                completeQuietly(emitter);
            }
        }
    }

    @Scheduled(fixedRate = 25_000L)
    public void sendHeartbeat() {
        if (emittersBySchool.isEmpty()) {
            return;
        }
        for (Map.Entry<Long, List<SseEmitter>> entry : emittersBySchool.entrySet()) {
            Long schoolId = entry.getKey();
            for (SseEmitter emitter : entry.getValue()) {
                try {
                    emitter.send(SseEmitter.event().comment("keepalive"));
                } catch (Exception ex) {
                    remove(schoolId, emitter);
                    completeQuietly(emitter);
                }
            }
        }
    }

    private void completeQuietly(SseEmitter emitter) {
        try {
            emitter.complete();
        } catch (Exception ignored) {
        }
    }

    private void remove(Long schoolId, SseEmitter emitter) {
        List<SseEmitter> emitters = emittersBySchool.get(schoolId);
        if (emitters != null) {
            emitters.remove(emitter);
            if (emitters.isEmpty()) {
                emittersBySchool.remove(schoolId);
            }
        }
    }
}
