package com.school.erp.service.notification;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

@Slf4j
@Service
public class NotificationSseService {

    private static final long SSE_TIMEOUT_MS = 30 * 60 * 1000L; // 30 minutes
    private static final int MAX_EMITTERS_PER_USER = 3;
    private final Map<Long, List<SseEmitter>> emittersByUser = new ConcurrentHashMap<>();

    /**
     * Registers an SSE emitter for the given user and sends an initial connected event.
     * Caps active emitters per user so leaked tabs never accumulate unbounded connections.
     */
    public SseEmitter subscribe(Long userId) {
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        List<SseEmitter> list = emittersByUser.computeIfAbsent(userId, k -> new CopyOnWriteArrayList<>());
        while (list.size() >= MAX_EMITTERS_PER_USER) {
            SseEmitter oldest = list.remove(0);
            try {
                oldest.complete();
            } catch (Exception ignored) {
            }
        }
        list.add(emitter);

        Runnable removeEmitter = () -> remove(userId, emitter);
        emitter.onCompletion(removeEmitter);
        emitter.onTimeout(removeEmitter);
        emitter.onError(ex -> removeEmitter.run());

        try {
            emitter.send(SseEmitter.event().name("connected").data("ok"));
        } catch (Exception ex) {
            removeEmitter.run();
            completeQuietly(emitter);
        }
        return emitter;
    }

    /**
     * Pushes a lightweight notification event to all active SSE connections for a user.
     */
    public void sendToUser(Long userId, Object payload) {
        if (userId == null) {
            return;
        }
        List<SseEmitter> emitters = emittersByUser.get(userId);
        if (emitters == null || emitters.isEmpty()) {
            return;
        }
        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event().name("notification").data(payload));
            } catch (Exception ex) {
                remove(userId, emitter);
                completeQuietly(emitter);
            }
        }
    }

    @org.springframework.scheduling.annotation.Scheduled(fixedRate = 25_000L)
    public void sendHeartbeat() {
        if (emittersByUser.isEmpty()) {
            return;
        }
        for (Map.Entry<Long, List<SseEmitter>> entry : emittersByUser.entrySet()) {
            Long userId = entry.getKey();
            for (SseEmitter emitter : entry.getValue()) {
                try {
                    emitter.send(SseEmitter.event().comment("keepalive"));
                } catch (Exception ex) {
                    remove(userId, emitter);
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

    private void remove(Long userId, SseEmitter emitter) {
        List<SseEmitter> emitters = emittersByUser.get(userId);
        if (emitters != null) {
            emitters.remove(emitter);
            if (emitters.isEmpty()) {
                emittersByUser.remove(userId);
            }
        }
    }
}
