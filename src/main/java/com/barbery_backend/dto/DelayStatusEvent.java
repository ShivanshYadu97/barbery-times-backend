package com.barbery_backend.dto;

import java.time.LocalDateTime;

public record DelayStatusEvent(
        Long shopId,
        Long barberId,
        String delayStatus,
        LocalDateTime triggerStartTime,
        LocalDateTime triggerEndTime,
        LocalDateTime serverTime
) {
    public static DelayStatusEvent from(DelayResponse response) {
        return new DelayStatusEvent(
                response.shopId(),
                response.barberId(),
                response.delayStatus(),
                response.triggerStartTime(),
                response.triggerEndTime(),
                LocalDateTime.now()
        );
    }

    public DelayStatusEvent withServerTime(LocalDateTime time) {
        return new DelayStatusEvent(
                shopId,
                barberId,
                delayStatus,
                triggerStartTime,
                triggerEndTime,
                time
        );
    }
}
