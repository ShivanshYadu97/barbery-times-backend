package com.barbery_backend.dto;

import com.barbery_backend.entity.Delay;

import java.time.LocalDateTime;

public record DelayResponse(
        Long id,
        Long shopId,
        Long barberId,
        Long customerId,
        Long currentQueueId,
        LocalDateTime estimatedStartTime,
        String delayStatus,
        LocalDateTime triggerStartTime,
        LocalDateTime triggerEndTime
) {
    public static DelayResponse from(Delay delay) {
        return new DelayResponse(
                delay.getId(),
                delay.getShop().getId(),
                delay.getBarber().getId(),
                delay.getCustomer() == null ? null : delay.getCustomer().getId(),
                delay.getCurrentQueue() == null ? null : delay.getCurrentQueue().getId(),
                delay.getEstimatedStartTime(),
                delay.getDelayStatus(),
                delay.getTriggerStartTime(),
                "ON".equals(delay.getDelayStatus())
                        ? null
                        : delay.getTriggerEndTime()
        );
    }
}
