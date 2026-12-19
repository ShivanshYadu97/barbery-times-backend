package com.barbery_backend.service;

import com.barbery_backend.dto.EstimatedWaitTimeEvent;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

@Service
public class EstimatedWaitTimeSseService {

    private final Map<String, Set<SseEmitter>> emittersByCustomer = new HashMap<>();

    public synchronized SseEmitter subscribe(
            Long shopId,
            Long barberId,
            Long customerId,
            Supplier<EstimatedWaitTimeEvent> initialEvent
    ) {
        String key = customerKey(shopId, barberId, customerId);
        SseEmitter emitter = new SseEmitter(0L);
        emittersByCustomer.computeIfAbsent(key, ignored -> new HashSet<>()).add(emitter);

        emitter.onCompletion(() -> remove(key, emitter));
        emitter.onTimeout(() -> remove(key, emitter));
        emitter.onError(error -> remove(key, emitter));

        try {
            send(emitter, initialEvent.get());
        } catch (IOException error) {
            remove(key, emitter);
            emitter.completeWithError(error);
            throw new IllegalStateException("Unable to start EWT SSE stream", error);
        } catch (RuntimeException error) {
            remove(key, emitter);
            emitter.completeWithError(error);
            throw error;
        }

        return emitter;
    }

    public synchronized void publish(EstimatedWaitTimeEvent event) {
        String key = customerKey(event.shopId(), event.barberId(), event.customerId());
        Set<SseEmitter> emitters = emittersByCustomer.get(key);
        if (emitters == null || emitters.isEmpty()) return;

        List<SseEmitter> disconnected = new ArrayList<>();
        for (SseEmitter emitter : new ArrayList<>(emitters)) {
            try {
                send(emitter, event);
            } catch (IOException | RuntimeException error) {
                disconnected.add(emitter);
            }
        }

        emitters.removeAll(disconnected);
        if (emitters.isEmpty()) emittersByCustomer.remove(key);
        disconnected.forEach(emitter -> emitter.complete());
    }

    public synchronized void publishQueueLeft(Long shopId, Long barberId) {
        String prefix = shopId + "_" + barberId + "_";
        List<String> emptyKeys = new ArrayList<>();
        List<Map.Entry<String, Set<SseEmitter>>> snapshot =
                new ArrayList<>(emittersByCustomer.entrySet());

        for (Map.Entry<String, Set<SseEmitter>> entry : snapshot) {
            String key = entry.getKey();
            Set<SseEmitter> emitters = entry.getValue();
            if (!key.startsWith(prefix)) continue;
            Long customerId = Long.valueOf(key.substring(prefix.length()));
            EstimatedWaitTimeEvent event = new EstimatedWaitTimeEvent(
                    shopId, barberId, customerId, null, "00:00:00", false, false
            );
            List<SseEmitter> disconnected = new ArrayList<>();
            for (SseEmitter emitter : new ArrayList<>(emitters)) {
                try {
                    send(emitter, event);
                } catch (IOException | RuntimeException error) {
                    disconnected.add(emitter);
                }
            }
            emitters.removeAll(disconnected);
            disconnected.forEach(SseEmitter::complete);
            if (emitters.isEmpty()) emptyKeys.add(key);
        }

        emptyKeys.forEach(emittersByCustomer::remove);
    }

    private void send(SseEmitter emitter, EstimatedWaitTimeEvent event) throws IOException {
        emitter.send(SseEmitter.event().name("estimated-wait-time").data(event));
    }

    private synchronized void remove(String key, SseEmitter emitter) {
        Set<SseEmitter> emitters = emittersByCustomer.get(key);
        if (emitters == null) return;
        emitters.remove(emitter);
        if (emitters.isEmpty()) emittersByCustomer.remove(key);
    }

    private String customerKey(Long shopId, Long barberId, Long customerId) {
        return shopId + "_" + barberId + "_" + customerId;
    }
}
