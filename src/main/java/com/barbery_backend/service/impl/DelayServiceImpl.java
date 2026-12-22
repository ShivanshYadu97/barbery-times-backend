package com.barbery_backend.service.impl;

import com.barbery_backend.entity.*;
import com.barbery_backend.dto.DelayResponse;
import com.barbery_backend.dto.DelayStatusEvent;
import com.barbery_backend.repository.CurrentQueueRepository;
import com.barbery_backend.repository.DelayRepository;
import com.barbery_backend.service.DelayService;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;


import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class DelayServiceImpl implements DelayService {

    private final DelayRepository delayRepository;
    private final CurrentQueueRepository currentQueueRepository;
    private final TaskScheduler taskScheduler;

    private final Map<String, Set<SseEmitter>> delayEmitters = new HashMap<>();

    @Override
    @Transactional
    public DelayResponse getDelayByShopAndBarber(Long shopId, Long barberId) {
        Delay delay = delayRepository.findByShopIdAndBarberId(shopId, barberId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Delay record not found for shopId=" + shopId
                                + " and barberId=" + barberId
                ));

        return DelayResponse.from(delay);
    }

    @Override
    public synchronized SseEmitter subscribeToDelayUpdates(Long shopId, Long barberId) {    //(Connection) Angular -> STS
        String topic = topicKey(shopId, barberId);
        SseEmitter emitter = new SseEmitter(0L);        //it handles the backend's opened connection
        delayEmitters.computeIfAbsent(topic, ignored -> new HashSet<>()).add(emitter);

        emitter.onCompletion(() -> removeEmitter(topic, emitter));
        emitter.onTimeout(() -> removeEmitter(topic, emitter));
        emitter.onError(error -> removeEmitter(topic, emitter));

        try {
            DelayStatusEvent initialState = DelayStatusEvent.from(  //On page reload case here we get the data back
                    getDelayByShopAndBarber(shopId, barberId)
            );
            sendDelayEvent(emitter, initialState);  //on reload cause of it we achieve the current state
        } catch (IOException error) {
            removeEmitter(topic, emitter);
            emitter.completeWithError(error);
            throw new IllegalStateException("Unable to start delay SSE stream", error);
        } catch (RuntimeException error) {
            removeEmitter(topic, emitter);
            emitter.completeWithError(error);
            throw error;
        }

        return emitter;
    }


    //it returns all the updated delay db's data to browser or frontend
    @Override
    public synchronized void publishDelayUpdate(DelayStatusEvent event) {
        String topic = topicKey(event.shopId(), event.barberId());
        Set<SseEmitter> emitters = delayEmitters.get(topic);        //this line checks ki - kaun kaun log (browsers) us barber ka delay dekh rahe hain, aur unki list nikaal raha hai
        if (emitters == null || emitters.isEmpty()) return;         //method returns if not found any connected client

        List<SseEmitter> disconnected = new ArrayList<>();
        for (SseEmitter emitter : emitters) {
            try {
                sendDelayEvent(emitter, event);
            } catch (IOException | RuntimeException error) {
                disconnected.add(emitter);
                emitter.completeWithError(error);
            }
        }

        emitters.removeAll(disconnected);
        if (emitters.isEmpty()) delayEmitters.remove(topic);
    }

    private void sendDelayEvent(SseEmitter emitter, DelayStatusEvent event) throws IOException { //it finally sends the event (data) to the browser
        emitter.send(SseEmitter.event().name("delay-status").data(event));
    }

    private synchronized void removeEmitter(String topic, SseEmitter emitter) {
        Set<SseEmitter> emitters = delayEmitters.get(topic);
        if (emitters == null) return;
        emitters.remove(emitter);
        if (emitters.isEmpty()) delayEmitters.remove(topic);
    }

    private String topicKey(Long shopId, Long barberId) {
        return shopId + "_" + barberId;
    }

    @Override
    @Transactional
    public Delay saveOrUpdateDelay(
            Shop shop,
            Barber barber,
            User customer,
            CurrentQueue currentQueue,
            LocalDateTime estimatedStartTime) {

        Optional<Delay> existingDelay =
                delayRepository.findByShopIdAndBarberId(
                        shop.getId(),
                        barber.getId()
                );

        Delay delay;

        if (existingDelay.isPresent()) {

            delay = existingDelay.get();

            delay.setCustomer(customer);
            delay.setCurrentQueue(currentQueue);
            delay.setEstimatedStartTime(estimatedStartTime);

        } else {

            delay = new Delay();

            delay.setShop(shop);
            delay.setBarber(barber);
            delay.setCustomer(customer);
            delay.setCurrentQueue(currentQueue);
            delay.setEstimatedStartTime(estimatedStartTime);
        }

        // A reused shop/barber Delay row must not carry the previous head's state.
        delay.setDelayStatus("OFF");
        delay.setTriggerStartTime(null);
        delay.setTriggerEndTime(null);

        return delayRepository.save(delay);
    }




    @Override
    @Transactional
    public String delayChecker(Long customerId, Long barberId, Long shopId) {

        // 1. Existing Delay row fetch karo
        Delay delay = delayRepository
                .findByCustomerIdAndBarberIdAndShopId(
                        customerId, barberId, shopId)
                .orElseThrow(() ->
                        new RuntimeException("Delay record not found"));

        // 2. EST check karo
        LocalDateTime currentTime = LocalDateTime.now();

        if (delay.getEstimatedStartTime().isAfter(currentTime)) {
            return null;
        }

        // 3. CurrentQueue record fetch karo
        CurrentQueue queue = currentQueueRepository
                .findByCustomerIdAndBarberIdAndShopId(
                        customerId, barberId, shopId)
                .orElseThrow(() ->
                        new RuntimeException("Queue record not found"));

        // 4. Service abhi start nahi hui
        if (queue.getServiceStartedAt() == null) {

            delay.setDelayStatus("ON");
            delay.setTriggerStartTime(currentTime);
            delay.setTriggerEndTime(null);
            delayRepository.save(delay);

            return "ON";
        }

        // 5. Service start ho chuki hai - OFF sirf ON ke baad
        if ("ON".equals(delay.getDelayStatus())) {

            delay.setDelayStatus("OFF");
            delay.setTriggerEndTime(currentTime);
            delayRepository.save(delay);

            return "OFF";
        }

        return null;
    }

    @Override
    @Transactional
    public void markDelayOffForCustomer(
            Long customerId,
            Long barberId,
            Long shopId) {

        delayRepository.markDelayOffForCustomer(
                customerId,
                barberId,
                shopId,
                LocalDateTime.now()
        );
    }




    public void delayStarter(
            Long customerId,
            Long barberId,
            Long shopId,
            LocalDateTime estimatedStartTime) {

        Runnable task = () -> {

            String status = delayChecker(
                    customerId,
                    barberId,
                    shopId
            );

            if (status != null) {
                System.out.println("Delay Status: " + status);

                // Yahan ON/OFF message bhejne ka logic aayega.
            }
        };

        Instant executionTime = estimatedStartTime
                .atZone(ZoneId.systemDefault())
                .toInstant();

        taskScheduler.schedule(task, executionTime);
    }

}
