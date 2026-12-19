package com.barbery_backend.dto;

import java.time.LocalDateTime;

public record EstimatedWaitTimeResponse(
        Long shopId,
        Long barberId,
        Long customerId,
        Integer queuePosition,
        LocalDateTime calculatedAt,
        LocalDateTime estimatedStartTime,
        long estimatedWaitSeconds
) {
}
