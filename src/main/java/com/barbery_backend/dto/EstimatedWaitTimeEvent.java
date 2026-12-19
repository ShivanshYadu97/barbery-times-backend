package com.barbery_backend.dto;

public record EstimatedWaitTimeEvent(
        Long shopId,
        Long barberId,
        Long customerId,
        Integer queuePosition,
        String estimatedWaitTime,
        boolean countdownRunning,
        boolean inQueue
) {
}
