package com.barbery_backend.controller;

import com.barbery_backend.dto.JoinQueueRequest;
import com.barbery_backend.dto.DelayResponse;
import com.barbery_backend.dto.QueueResponse;
import com.barbery_backend.dto.EstimatedWaitTimeResponse;
import com.barbery_backend.service.EstimatedWaitTimeService;
import com.barbery_backend.entity.CurrentQueue;
import com.barbery_backend.service.JoinQueueService;
import com.barbery_backend.service.DelayService;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/queue")
@CrossOrigin(origins = "http://localhost:4200")
public class JoinQueueController {

    private final JoinQueueService joinQueueService;
    private final DelayService delayService;
    private final EstimatedWaitTimeService estimatedWaitTimeService;

    public JoinQueueController(
            JoinQueueService joinQueueService,
            DelayService delayService,
            EstimatedWaitTimeService estimatedWaitTimeService
    ) {
        this.joinQueueService = joinQueueService;
        this.delayService = delayService;
        this.estimatedWaitTimeService = estimatedWaitTimeService;
    }


    //Join Queue using this API
    @PostMapping("/join")
    public ResponseEntity<CurrentQueue> joinQueue(
            @RequestBody JoinQueueRequest request
    ) {
        CurrentQueue queueEntry = joinQueueService.joinQueue(request);

        return ResponseEntity.ok(queueEntry);
    }


    @DeleteMapping("/clear")
    public ResponseEntity<String> clearQueue() {

        joinQueueService.clearQueue();

        return ResponseEntity.ok("Current queue cleared successfully");
    }


    //Used for currntly getting the updated Queue List
    @GetMapping("/shop/{shopId}/barber/{barberId}")
    public ResponseEntity<List<QueueResponse>> getQueueByShopAndBarber(
            @PathVariable Long shopId,
            @PathVariable Long barberId
    ) {
        List<QueueResponse> queue =
                joinQueueService.getQueueByShopAndBarber(shopId, barberId);

        return ResponseEntity.ok(queue);
    }

    @GetMapping("/shop/{shopId}/barber/{barberId}/delay")
    public ResponseEntity<DelayResponse> getDelayByShopAndBarber(
            @PathVariable Long shopId,
            @PathVariable Long barberId
    ) {
        return ResponseEntity.ok(
                delayService.getDelayByShopAndBarber(shopId, barberId)
        );
    }


    // ==========================================
    // Opens SSE connection or Opened connection for browser
    // ==========================================

    @GetMapping(value = "/delay/events", produces = "text/event-stream")
    public SseEmitter subscribeToDelayUpdates(
            @RequestParam Long shopId,
            @RequestParam Long barberId
    ) {
        return delayService.subscribeToDelayUpdates(shopId, barberId);
    }


    @GetMapping("/shop/{shopId}/customer/{customerId}")
    public ResponseEntity<QueueResponse> getQueueByShopAndCustomer(
            @PathVariable Long shopId,
            @PathVariable Long customerId
    ) {
        QueueResponse queue =
                joinQueueService.getQueueByShopAndCustomer(
                        shopId,
                        customerId
                );

        return ResponseEntity.ok(queue);
    }

    @GetMapping("/estimated-wait-time")
    public ResponseEntity<EstimatedWaitTimeResponse> getEstimatedWaitTime(
            @RequestParam Long shopId,
            @RequestParam Long barberId,
            @RequestParam Long customerId
    ) {
        return ResponseEntity.ok(
                joinQueueService.getEstimatedWaitTime(shopId, barberId, customerId)
        );
    }

    @GetMapping(value = "/estimated-wait-time/events", produces = "text/event-stream")
    public SseEmitter subscribeToEstimatedWaitTime(
            @RequestParam Long shopId,
            @RequestParam Long barberId,
            @RequestParam Long customerId
    ) {
        return estimatedWaitTimeService.subscribe(shopId, barberId, customerId);
    }



    // ==========================================
    // START SERVICE by barber
    // ==========================================

    @PostMapping("/{queueId}/start")
    public ResponseEntity<CurrentQueue> startService(
            @PathVariable Long queueId
    ) {

        CurrentQueue queueEntry =
                joinQueueService.startService(queueId);

        return ResponseEntity.ok(queueEntry);
    }



    // ==========================================
    // STOP SERVICE by barber
    // ==========================================

    @PostMapping("/{queueId}/stop")
    public ResponseEntity<String> stopService(
            @PathVariable Long queueId
    ) {

        joinQueueService.stopService(queueId);

        return ResponseEntity.ok(
                "Service stopped and queue updated successfully"
        );
    }


    // ==========================================
    // MARK NOT PRESENT by barber
    // ==========================================


    @PostMapping("/{queueId}/not-present")
    public ResponseEntity<String> markNotPresent(
            @PathVariable Long queueId
    ) {

        joinQueueService.markNotPresent(queueId);

        return ResponseEntity.ok(
                "Customer marked as not present successfully"
        );
    }



    // ==========================================
    // ADD EXTRA SERVICE by barber
    // ==========================================



    @PostMapping("/{queueId}/extra-services")
    public ResponseEntity<CurrentQueue> addExtraServices(
            @PathVariable Long queueId,
            @RequestBody List<Long> serviceIds
    ) {
        CurrentQueue queueEntry =
                joinQueueService.addExtraServices(
                        queueId,
                        serviceIds
                );

        return ResponseEntity.ok(queueEntry);
    }


}
