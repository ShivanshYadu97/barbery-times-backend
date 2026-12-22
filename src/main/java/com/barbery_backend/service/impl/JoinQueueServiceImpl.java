package com.barbery_backend.service.impl;

import com.barbery_backend.dto.JoinQueueRequest;
import com.barbery_backend.dto.QueueResponse;
import com.barbery_backend.dto.EstimatedWaitTimeResponse;
import com.barbery_backend.entity.*;
import com.barbery_backend.enums.EntryType;
import com.barbery_backend.enums.QueueStatus;
import com.barbery_backend.repository.*;
import com.barbery_backend.service.DelayService;
import com.barbery_backend.service.JoinQueueService;
import jakarta.transaction.Transactional;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.Duration;
import java.util.List;
import java.util.stream.Collectors;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.function.Function;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class JoinQueueServiceImpl implements JoinQueueService {

    private final CurrentQueueRepository currentQueueRepository;
    private final ShopRepository shopRepository;
    private final UserRepository userRepository;
    private final BarberRepository barberRepository;
    private final BarberMenuRepository barberMenuRepository;
    private final ProcessedRepository processedRepository;
    private final DelayService delayService;
    private final DelayRepository delayRepository;

    public JoinQueueServiceImpl(
            CurrentQueueRepository currentQueueRepository,
            ShopRepository shopRepository,
            UserRepository userRepository,
            BarberRepository barberRepository,
            BarberMenuRepository barberMenuRepository,
            ProcessedRepository processedRepository,
            DelayService delayService,
            DelayRepository delayRepository
    ) {
        this.currentQueueRepository = currentQueueRepository;
        this.shopRepository = shopRepository;
        this.userRepository = userRepository;
        this.barberRepository = barberRepository;
        this.barberMenuRepository = barberMenuRepository;
        this.processedRepository = processedRepository;
        this.delayService = delayService;
        this.delayRepository = delayRepository;
    }

// ==========================================
// JOIN QUEUE
// ==========================================

    @Override
    @Transactional
    public CurrentQueue joinQueue(JoinQueueRequest request) {

        // Validate entry type
        if (request.getEntryType() == null ||
                request.getEntryType().isBlank()) {
            throw new IllegalArgumentException(
                    "Entry type is required: ONLINE or WALK_IN"
            );
        }

        EntryType entryType;

        try {
            entryType = EntryType.valueOf(
                    request.getEntryType().trim().toUpperCase()
            );
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(
                    "Invalid entry type. Allowed values: ONLINE, WALK_IN"
            );
        }

        // 1. Validate Shop
        Shop shop = shopRepository.findById(request.getShopId())
                .orElseThrow(() -> new RuntimeException("Shop not found"));

        // 2. Shop must be open
        if (!shop.isOpen()) {
            throw new RuntimeException("Shop is currently closed");
        }

        // 3. Validate Customer
        User customer = userRepository.findById(request.getCustomerId())
                .orElseThrow(() -> new RuntimeException("Customer not found"));

        // 4. Validate selected Barber
        Barber barber = null;

        if (request.getBarberId() != null) {

            barber = barberRepository.findById(request.getBarberId())
                    .orElseThrow(() -> new RuntimeException("Barber not found"));

            if (!barber.getShop().getId().equals(shop.getId())) {
                throw new RuntimeException("Barber does not belong to this shop");
            }

            if (!barber.isActive()) {
                throw new RuntimeException("Barber is inactive");
            }

            if (!barber.isShiftActive()) {
                throw new RuntimeException("Barber is not currently on shift");
            }
        }

        // 5. Validate Services
        if (request.getServiceIds() == null ||
                request.getServiceIds().isEmpty()) {

            throw new RuntimeException(
                    "At least one service must be selected"
            );
        }

        List<BarberMenu> services =
                barberMenuRepository.findAllById(request.getServiceIds());

        if (services.size() != request.getServiceIds().size()) {
            throw new RuntimeException(
                    "One or more services not found"
            );
        }

        // 6. Calculate total price and duration
        int totalPrice = 0;
        int totalDurationMinutes = 0;

        for (BarberMenu service : services) {

            if (!service.isActive()) {
                throw new RuntimeException(
                        "Service is inactive: " + service.getName()
                );
            }

            if (!service.getShop().getId().equals(shop.getId())) {
                throw new RuntimeException(
                        "Service does not belong to this shop: "
                                + service.getName()
                );
            }

            totalPrice += service.getPrice();
            totalDurationMinutes += service.getDurationMinutes();
        }

        // 7. Convert service names into comma-separated String
        String serviceNames = services.stream()
                .map(BarberMenu::getName)
                .collect(Collectors.joining(","));

        // 8. Get current queue
        List<CurrentQueue> currentQueue =
                currentQueueRepository
                        .findByShopIdOrderByQueuePositionAsc(shop.getId());

        // 9. Calculate next queue position
        int queuePosition = currentQueue.size() + 1;

        // 10. Current time
        LocalDateTime joinedAt = LocalDateTime.now();

        // 11. Calculate estimated start time
        LocalDateTime estimatedStartTime = joinedAt;

        for (CurrentQueue queueEntry : currentQueue) {

            if (queueEntry.getStatus() == QueueStatus.WAITING
                    || queueEntry.getStatus() == QueueStatus.CALLED
                    || queueEntry.getStatus() == QueueStatus.IN_SERVICE) {

                estimatedStartTime =
                        estimatedStartTime.plusMinutes(
                                queueEntry.getTotalDurationMinutes()
                        );
            }
        }

        // 12. Create CurrentQueue entity
        CurrentQueue queueEntry = CurrentQueue.builder()
                .shop(shop)
                .customer(customer)
                .barber(barber)
                .entryType(entryType)
                .queuePosition(queuePosition)
                .services(serviceNames)
                .totalPrice(totalPrice)
                .totalDurationMinutes(totalDurationMinutes)
                .joinedAt(joinedAt)
                .estimatedStartTime(estimatedStartTime)
                .serviceStartedAt(null)
                .status(QueueStatus.WAITING)
                .build();

        // 13. Save queue entry
        CurrentQueue savedQueue = currentQueueRepository.save(queueEntry);

        // 14. If queue position is 1, save/update Delay table
        if (savedQueue.getQueuePosition() == 1 &&
                savedQueue.getBarber() != null) {

            delayService.saveOrUpdateDelay(
                    savedQueue.getShop(),
                    savedQueue.getBarber(),
                    savedQueue.getCustomer(),
                    savedQueue,
                    savedQueue.getEstimatedStartTime()
            );

            //here the scheduler method will run
            delayService.delayStarter(
                    savedQueue.getCustomer().getId(),
                    savedQueue.getBarber().getId(),
                    savedQueue.getShop().getId(),
                    savedQueue.getEstimatedStartTime()
            );

        }

        return savedQueue;
    }


    // ==========================================
    // REMOVE ALL FROM QUEUE
    // ==========================================

    @Override
    public void clearQueue() {
        currentQueueRepository.deleteAll();
    }


    // ==========================================
    // GET QUEUE BY SHOP + BARBER
    // ==========================================

    @Override
    public List<QueueResponse> getQueueByShopAndBarber(
            Long shopId,
            Long barberId
    ) {

        List<CurrentQueue> queueEntries =
                currentQueueRepository
                        .findByShopIdAndBarberIdOrderByQueuePositionAsc(
                                shopId,
                                barberId
                        );

        return queueEntries.stream()
                .map(queue -> QueueResponse.builder()
                        .id(queue.getId())
                        .customerId(queue.getCustomer().getId())
                        .customerName(queue.getCustomer().getName())
                        .barberId(
                                queue.getBarber() != null
                                        ? queue.getBarber().getId()
                                        : null
                        )
                        .queuePosition(queue.getQueuePosition())
                        .services(queue.getServices())
                        .totalPrice(queue.getTotalPrice())
                        .totalDurationMinutes(
                                queue.getTotalDurationMinutes()
                        )
                        .joinedAt(queue.getJoinedAt())
                        .estimatedStartTime(
                                queue.getEstimatedStartTime()
                        )

                        // IMPORTANT:
                        // Refresh ke baad timer ke liye
                        // service start time frontend ko bhejna hai
                        .serviceStartedAt(
                                queue.getServiceStartedAt()
                        )

                        .status(queue.getStatus())
                        .build()
                )
                .collect(Collectors.toList());
    }


    // ==========================================
    // GET QUEUE BY SHOP + CUSTOMER
    // ==========================================

    @Override
    public QueueResponse getQueueByShopAndCustomer(
            Long shopId,
            Long customerId
    ) {

        CurrentQueue queue =
                currentQueueRepository
                        .findByShopIdAndCustomerId(
                                shopId,
                                customerId
                        )
                        .orElseThrow(() ->
                                new RuntimeException(
                                        "Customer is not currently in the queue"
                                )
                        );

        return QueueResponse.builder()
                .id(queue.getId())
                .customerId(queue.getCustomer().getId())
                .customerName(queue.getCustomer().getName())
                .barberId(
                        queue.getBarber() != null
                                ? queue.getBarber().getId()
                                : null
                )
                .queuePosition(queue.getQueuePosition())
                .services(queue.getServices())
                .totalPrice(queue.getTotalPrice())
                .totalDurationMinutes(
                        queue.getTotalDurationMinutes()
                )
                .joinedAt(queue.getJoinedAt())
                .estimatedStartTime(
                        queue.getEstimatedStartTime()
                )

                // IMPORTANT:
                // Customer side ko bhi service start time milega
                .serviceStartedAt(
                        queue.getServiceStartedAt()
                )

                .status(queue.getStatus())
                .build();
    }

    @Override
    @Transactional
    public EstimatedWaitTimeResponse getEstimatedWaitTime(
            Long shopId,
            Long barberId,
            Long customerId
    ) {
        List<CurrentQueue> queue = currentQueueRepository
                .findByShopIdAndBarberIdOrderByQueuePositionAsc(shopId, barberId);

        LocalDateTime calculatedAt = LocalDateTime.now();
        long waitSeconds = 0;
        CurrentQueue targetCustomer = null;

        for (CurrentQueue entry : queue) {
            if (entry.getCustomer().getId().equals(customerId)) {
                targetCustomer = entry;
                break;
            }

            if (entry.getStatus() == QueueStatus.IN_SERVICE
                    && entry.getServiceStartedAt() != null) {
                long plannedSeconds = entry.getTotalDurationMinutes() * 60L;
                long elapsedSeconds = Math.max(
                        0,
                        Duration.between(entry.getServiceStartedAt(), calculatedAt).getSeconds()
                );
                waitSeconds += Math.max(0, plannedSeconds - elapsedSeconds);
            } else {
                waitSeconds += entry.getTotalDurationMinutes() * 60L;
            }
        }

        if (targetCustomer == null) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Customer is not in this shop and barber's queue"
            );
        }

        // A customer already in service has already reached their estimated start time.
        if (targetCustomer.getStatus() == QueueStatus.IN_SERVICE) {
            waitSeconds = 0;
        }

        LocalDateTime estimatedStartTime = calculatedAt.plusSeconds(waitSeconds);
        return new EstimatedWaitTimeResponse(
                shopId,
                barberId,
                customerId,
                targetCustomer.getQueuePosition(),
                calculatedAt,
                estimatedStartTime,
                waitSeconds
        );
    }


    // ==========================================
    // START SERVICE AT BARBER SIDE
    // ==========================================

    @Override
    @Transactional
    public CurrentQueue startService(Long queueId) {

        // 1. Queue entry find karo
        CurrentQueue queue =
                currentQueueRepository
                        .findById(queueId)
                        .orElseThrow(() ->
                                new RuntimeException(
                                        "Queue entry not found"
                                )
                        );

        // 2. Sirf WAITING customer hi service start kar sakta hai
        if (queue.getStatus() != QueueStatus.WAITING) {

            throw new RuntimeException(
                    "Customer is not in WAITING status"
            );
        }

        // 3. Service start time save karo
        queue.setServiceStartedAt(
                LocalDateTime.now()
        );

        // 4. Status WAITING → IN_SERVICE
        queue.setStatus(
                QueueStatus.IN_SERVICE
        );

        // 5. Updated queue database mein save karo
        CurrentQueue savedQueue = currentQueueRepository.save(queue);

        // 6. Turn off an active delay for this customer, if a row exists.
        if (queue.getBarber() != null) {
            delayService.markDelayOffForCustomer(
                    queue.getCustomer().getId(),
                    queue.getBarber().getId(),
                    queue.getShop().getId()
            );
        }

        return savedQueue;
    }



    // ==========================================
    // STOP SERVICE AT BARBER SIDE
    // ==========================================


    @Override
    @Transactional
    public void stopService(Long queueId) {

        CurrentQueue queue = currentQueueRepository
                .findById(queueId)
                .orElseThrow(() ->
                        new RuntimeException("Queue entry not found")
                );

        if (queue.getStatus() != QueueStatus.IN_SERVICE) {
            throw new RuntimeException(
                    "Customer is not currently in service"
            );
        }

        LocalDateTime serviceCompletedAt =
                LocalDateTime.now();

        // 1. Move completed customer to Processed
        Processed processed = Processed.builder()
                .transactionId(null)
                .shop(queue.getShop())
                .customer(queue.getCustomer())
                .barber(queue.getBarber())
                .entryType(queue.getEntryType())
                .services(queue.getServices())
                .totalPrice(queue.getTotalPrice())
                .totalDurationMinutes(queue.getTotalDurationMinutes())
                .joinedAt(queue.getJoinedAt())
                .serviceStartedAt(queue.getServiceStartedAt())
                .serviceCompletedAt(serviceCompletedAt)
                .status(ProcessedStatus.COMPLETED)
                .paymentStatus(PaymentStatus.PENDING)
                .paymentMethod(null)
                .createdAt(serviceCompletedAt)
                .build();

        processedRepository.save(processed);

        // 2. Clear the Delay foreign-key reference before deleting the queue row.
        delayRepository.findByCurrentQueueId(queue.getId())
                .ifPresent(delay -> {
                    delay.setCurrentQueue(null);
                    delayRepository.saveAndFlush(delay);
                });

        // 3. Remove current customer
        currentQueueRepository.delete(queue);

        // 4. Get remaining customers of same barber
        List<CurrentQueue> remainingQueue =
                currentQueueRepository
                        .findByShopIdAndBarberIdOrderByQueuePositionAsc(
                                queue.getShop().getId(),
                                queue.getBarber().getId()
                        );

        // 5. Recalculate position + estimated start time
        int position = 1;

        LocalDateTime nextStartTime =
                serviceCompletedAt;

        for (CurrentQueue remaining : remainingQueue) {

            // Queue position
            remaining.setQueuePosition(position++);

            // First waiting customer starts NOW
            remaining.setEstimatedStartTime(
                    nextStartTime
            );

            // Next customer's estimated time
            nextStartTime =
                    nextStartTime.plusMinutes(
                            remaining.getTotalDurationMinutes()
                    );
        }

        // 6. Save updated queue
        currentQueueRepository.saveAll(remainingQueue);

        // 7. Arm the Delay row for the newly promoted queue head.
        if (!remainingQueue.isEmpty()) {
            armDelayForQueueHead(remainingQueue.get(0));
        }
    }


    // ==========================================
    // MARK NOT PRESENT AT BARBER SIDE
    // ==========================================

    @Override
    @Transactional
    public void markNotPresent(Long queueId) {

        CurrentQueue queue = currentQueueRepository.findById(queueId)
                .orElseThrow(() -> new RuntimeException("Queue entry not found"));

        if (queue.getStatus() != QueueStatus.WAITING) {
            throw new RuntimeException(
                    "Only WAITING customer can be marked as not present"
            );
        }

        boolean removedQueueHead = queue.getQueuePosition() == 1;
        LocalDateTime processedAt = LocalDateTime.now();

        // Save customer details in Processed table
        Processed processed = Processed.builder()
                .transactionId(null)
                .shop(queue.getShop())
                .customer(queue.getCustomer())
                .barber(queue.getBarber())
                .entryType(queue.getEntryType())
                .services(queue.getServices())
                .totalPrice(queue.getTotalPrice())
                .totalDurationMinutes(queue.getTotalDurationMinutes())
                .joinedAt(queue.getJoinedAt())
                .serviceStartedAt(null)
                .serviceCompletedAt(null)
                .status(ProcessedStatus.SKIPPED)
                .paymentStatus(PaymentStatus.PENDING)
                .paymentMethod(null)
                .createdAt(processedAt)
                .build();

        processedRepository.save(processed);

        // Remove reference from Delay table before deleting CurrentQueue
        delayRepository.findByCurrentQueueId(queue.getId())
                .ifPresent(delay -> {
                    delay.setCurrentQueue(null);
                    delayRepository.save(delay);
                });

        // Delete customer from CurrentQueue
        currentQueueRepository.delete(queue);

        // Update remaining queue positions
        List<CurrentQueue> remainingQueue =
                currentQueueRepository.findByShopIdAndBarberIdOrderByQueuePositionAsc(
                        queue.getShop().getId(),
                        queue.getBarber().getId()
                );

        int position = 1;
        LocalDateTime nextStartTime = LocalDateTime.now();

        for (CurrentQueue remaining : remainingQueue) {
            remaining.setQueuePosition(position++);
            remaining.setEstimatedStartTime(nextStartTime);
            nextStartTime = nextStartTime.plusMinutes(
                    remaining.getTotalDurationMinutes()
            );
        }

        currentQueueRepository.saveAll(remainingQueue);

        // Only the queue head owns the barber's Delay state.
        if (removedQueueHead && queue.getBarber() != null) {
            if (!remainingQueue.isEmpty()) {
                armDelayForQueueHead(remainingQueue.get(0));
            } else {
                delayService.markDelayOffForCustomer(
                        queue.getCustomer().getId(),
                        queue.getBarber().getId(),
                        queue.getShop().getId()
                );
            }
        }
    }

    private void armDelayForQueueHead(CurrentQueue newHead) {
        if (newHead.getStatus() != QueueStatus.WAITING
                || newHead.getServiceStartedAt() != null
                || newHead.getBarber() == null) {
            return;
        }

        delayService.saveOrUpdateDelay(
                newHead.getShop(),
                newHead.getBarber(),
                newHead.getCustomer(),
                newHead,
                newHead.getEstimatedStartTime()
        );

        // The scheduled check must see the committed queue and Delay row.
        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        delayService.delayStarter(
                                newHead.getCustomer().getId(),
                                newHead.getBarber().getId(),
                                newHead.getShop().getId(),
                                newHead.getEstimatedStartTime()
                        );
                    }
                }
        );
    }



    // ==========================================
    // ADD EXTRA SERVICE AT BARBER SIDE
    // ==========================================



    @Override
    @Transactional
    public CurrentQueue addExtraServices(
            Long queueId,
            List<Long> serviceIds
    ) {

        // 1. Validate selected service IDs
        if (serviceIds == null || serviceIds.isEmpty()) {
            throw new RuntimeException(
                    "At least one extra service must be selected"
            );
        }

        // Remove duplicate IDs while preserving selection order
        List<Long> uniqueServiceIds =
                new ArrayList<>(new LinkedHashSet<>(serviceIds));

        if (uniqueServiceIds.contains(null)) {
            throw new RuntimeException("Service ID cannot be null");
        }

        // 2. Find existing customer queue entry
        CurrentQueue queue = currentQueueRepository
                .findById(queueId)
                .orElseThrow(() ->
                        new RuntimeException("Queue entry not found")
                );

        // 3. Extra services can only be added to an in-service customer
        if (queue.getStatus() != QueueStatus.IN_SERVICE) {
            throw new RuntimeException(
                    "Extra services can only be added to a customer currently in service"
            );
        }

        if (queue.getServiceStartedAt() == null) {
            throw new RuntimeException(
                    "Service start time is missing for this customer"
            );
        }

        if (queue.getBarber() == null) {
            throw new RuntimeException(
                    "Barber is not assigned to this customer"
            );
        }

        // 4. Fetch all selected services
        List<BarberMenu> selectedServices =
                barberMenuRepository.findAllById(uniqueServiceIds);

        if (selectedServices.size() != uniqueServiceIds.size()) {
            throw new RuntimeException(
                    "One or more selected services were not found"
            );
        }

        // Preserve the order of IDs sent by the frontend
        Map<Long, BarberMenu> servicesById =
                selectedServices.stream().collect(
                        java.util.stream.Collectors.toMap(
                                BarberMenu::getId,
                                Function.identity()
                        )
                );

        List<BarberMenu> orderedServices = uniqueServiceIds.stream()
                .map(servicesById::get)
                .collect(java.util.stream.Collectors.toList());

        // 5. Validate every selected service
        for (BarberMenu service : orderedServices) {

            if (!service.isActive()) {
                throw new RuntimeException(
                        "Service is inactive: " + service.getName()
                );
            }

            if (!service.getShop().getId()
                    .equals(queue.getShop().getId())) {
                throw new RuntimeException(
                        "Service does not belong to this shop: "
                                + service.getName()
                );
            }
        }

        // 6. Append service names and calculate extra price/duration
        StringBuilder updatedServiceNames =
                new StringBuilder(
                        queue.getServices() == null
                                ? ""
                                : queue.getServices().trim()
                );

        int additionalPrice = 0;
        int additionalDuration = 0;

        for (BarberMenu service : orderedServices) {

            if (updatedServiceNames.length() > 0) {
                updatedServiceNames.append(", ");
            }

            updatedServiceNames.append(service.getName());

            additionalPrice += service.getPrice();
            additionalDuration += service.getDurationMinutes();
        }

        if (updatedServiceNames.length() > 500) {
            throw new RuntimeException(
                    "Combined service names exceed the maximum allowed length"
            );
        }

        // 7. Update the current customer's queue entry
        queue.setServices(updatedServiceNames.toString());

        queue.setTotalPrice(
                queue.getTotalPrice() + additionalPrice
        );

        queue.setTotalDurationMinutes(
                queue.getTotalDurationMinutes() + additionalDuration
        );

        // Save the updated current customer
        currentQueueRepository.save(queue);

        // 8. Fetch this barber's queue in queue-position order
        List<CurrentQueue> barberQueue =
                currentQueueRepository
                        .findByShopIdAndBarberIdOrderByQueuePositionAsc(
                                queue.getShop().getId(),
                                queue.getBarber().getId()
                        );

        // 9. Recalculate estimated times for the entire barber queue
        LocalDateTime nextStartTime = null;

        for (CurrentQueue customer : barberQueue) {

            if (customer.getStatus() == QueueStatus.IN_SERVICE) {

                // Current service end time uses the updated duration
                if (customer.getServiceStartedAt() == null) {
                    throw new RuntimeException(
                            "Service start time is missing for queue ID: "
                                    + customer.getId()
                    );
                }

                // Keep the active customer's start time consistent
                customer.setEstimatedStartTime(
                        customer.getServiceStartedAt()
                );

                nextStartTime =
                        customer.getServiceStartedAt()
                                .plusMinutes(
                                        customer.getTotalDurationMinutes()
                                );

            } else if (
                    customer.getStatus() == QueueStatus.WAITING
                            || customer.getStatus() == QueueStatus.CALLED
            ) {

                // Update this customer's estimated start time
                if (nextStartTime != null) {

                    customer.setEstimatedStartTime(nextStartTime);

                    nextStartTime =
                            nextStartTime.plusMinutes(
                                    customer.getTotalDurationMinutes()
                            );
                }
            }
        }

        // 10. Persist all updated queue timings
        currentQueueRepository.saveAll(barberQueue);

        // 11. Return the updated current customer
        return queue;
    }


}
