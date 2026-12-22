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
    private record Connection(SseEmitter emitter, Long schoolId, String role) {}

    private final Map<Long, List<Connection>> emittersByUser = new ConcurrentHashMap<>();

    /**
     * Registers an SSE emitter for the given user and sends an initial connected event.
     * Caps active emitters per user so leaked tabs never accumulate unbounded connections.
     */
    public SseEmitter subscribe(Long userId, Long schoolId, String role) {
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        List<Connection> list = emittersByUser.computeIfAbsent(userId, k -> new CopyOnWriteArrayList<>());
        while (list.size() >= MAX_EMITTERS_PER_USER) {
            SseEmitter oldest = list.remove(0).emitter();
            try {
                oldest.complete();
            } catch (Exception ignored) {
            }
        }
        list.add(new Connection(emitter, schoolId, role));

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
    public void sendToUser(Long userId, Long schoolId, String role, Object payload) {
        if (userId == null) {
            return;
        }
        List<Connection> emitters = emittersByUser.get(userId);
        if (emitters == null || emitters.isEmpty()) {
            return;
        }
        for (Connection connection : emitters) {
            if (!java.util.Objects.equals(connection.schoolId(), schoolId) || !role.equals(connection.role())) {
                continue;
            }
            SseEmitter emitter = connection.emitter();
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
        for (Map.Entry<Long, List<Connection>> entry : emittersByUser.entrySet()) {
            Long userId = entry.getKey();
            for (Connection connection : entry.getValue()) {
                SseEmitter emitter = connection.emitter();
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
        List<Connection> emitters = emittersByUser.get(userId);
        if (emitters != null) {
            emitters.removeIf(connection -> connection.emitter() == emitter);
            if (emitters.isEmpty()) {
                emittersByUser.remove(userId);
            }
        }
    }
}
