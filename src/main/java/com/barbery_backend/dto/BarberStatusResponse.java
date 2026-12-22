package com.barbery_backend.dto;

import java.time.LocalDateTime;

public record BarberStatusResponse(
        Long id,
        String name,
        String email,
        String phone,
        boolean active,
        boolean shiftActive,
        LocalDateTime shiftStartedAt,
        long todayServices,
        String currentStatus
) {
}
