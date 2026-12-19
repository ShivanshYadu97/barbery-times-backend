package com.barbery_backend.service;

import com.barbery_backend.dto.EstimatedWaitTimeEvent;
import com.barbery_backend.entity.CurrentQueue;
import com.barbery_backend.enums.QueueStatus;
import com.barbery_backend.repository.CurrentQueueRepository;
import jakarta.transaction.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class EstimatedWaitTimeService {

    private final CurrentQueueRepository currentQueueRepository;
    private final EstimatedWaitTimeSseService sseService;

    public EstimatedWaitTimeService(
            CurrentQueueRepository currentQueueRepository,
            EstimatedWaitTimeSseService sseService
    ) {
        this.currentQueueRepository = currentQueueRepository;
        this.sseService = sseService;
    }

    @Transactional
    public SseEmitter subscribe(Long shopId, Long barberId, Long customerId) {
        return sseService.subscribe(
                shopId,
                barberId,
                customerId,
                () -> calculateForCustomer(shopId, barberId, customerId)
        );
    }

    @Transactional
    public void recalculateAndPublish(Long shopId, Long barberId) {
        List<CurrentQueue> queue = currentQueueRepository
                .findByShopIdAndBarberIdOrderByQueuePositionAsc(shopId, barberId);

        if (queue.isEmpty()) {
            sseService.publishQueueLeft(shopId, barberId);
            return;
        }

        LocalDateTime calculatedAt = LocalDateTime.now();
        for (int targetIndex = 0; targetIndex < queue.size(); targetIndex++) {
            sseService.publish(calculateForIndex(queue, targetIndex, calculatedAt));
        }
    }

    @Transactional
    public EstimatedWaitTimeEvent calculateForCustomer(
            Long shopId,
            Long barberId,
            Long customerId
    ) {
        List<CurrentQueue> queue = currentQueueRepository
                .findByShopIdAndBarberIdOrderByQueuePositionAsc(shopId, barberId);

        for (int index = 0; index < queue.size(); index++) {
            if (queue.get(index).getCustomer().getId().equals(customerId)) {
                return calculateForIndex(queue, index, LocalDateTime.now());
            }
        }

        throw new ResponseStatusException(
                HttpStatus.NOT_FOUND,
                "Customer is not in this shop and barber's queue"
        );
    }

    private EstimatedWaitTimeEvent calculateForIndex(
            List<CurrentQueue> queue,
            int targetIndex,
            LocalDateTime calculatedAt
    ) {
        CurrentQueue head = queue.get(0);
        boolean headServiceStarted = head.getServiceStartedAt() != null;
        long waitSeconds = 0;
        boolean countdownRunning = false;

        if (targetIndex > 0) {
            if (headServiceStarted) {
                long plannedHeadSeconds = head.getTotalDurationMinutes() * 60L;
                long elapsedSeconds = Math.max(
                        0,
                        Duration.between(head.getServiceStartedAt(), calculatedAt).getSeconds()
                );
                waitSeconds = Math.max(0, plannedHeadSeconds - elapsedSeconds);

                for (int index = 1; index < targetIndex; index++) {
                    waitSeconds += queue.get(index).getTotalDurationMinutes() * 60L;
                }
                countdownRunning = true;
            } else {
                for (int index = 0; index < targetIndex; index++) {
                    waitSeconds += queue.get(index).getTotalDurationMinutes() * 60L;
                }
            }
        }

        CurrentQueue target = queue.get(targetIndex);
        return new EstimatedWaitTimeEvent(
                target.getShop().getId(),
                target.getBarber().getId(),
                target.getCustomer().getId(),
                target.getQueuePosition(),
                formatDuration(waitSeconds),
                countdownRunning,
                true
        );
    }

    private String formatDuration(long totalSeconds) {
        long hours = totalSeconds / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        long seconds = totalSeconds % 60;
        return "%02d:%02d:%02d".formatted(hours, minutes, seconds);
    }
}
