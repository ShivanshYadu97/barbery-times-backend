package com.barbery_backend.service;

import com.barbery_backend.entity.*;
import com.barbery_backend.dto.DelayResponse;
import com.barbery_backend.dto.DelayStatusEvent;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.LocalDateTime;

public interface DelayService {

    DelayResponse getDelayByShopAndBarber(Long shopId, Long barberId);

    SseEmitter subscribeToDelayUpdates(Long shopId, Long barberId);

    void publishDelayUpdate(DelayStatusEvent event);

    Delay saveOrUpdateDelay(
            Shop shop,
            Barber barber,
            User customer,
            CurrentQueue currentQueue,
            LocalDateTime estimatedStartTime
    );

    String delayChecker(
            Long customerId,
            Long barberId,
            Long shopId
    );

    void markDelayOffForCustomer(
            Long customerId,
            Long barberId,
            Long shopId
    );

    void delayStarter(
            Long customerId,
            Long barberId,
            Long shopId,
            LocalDateTime estimatedStartTime
    );

}
