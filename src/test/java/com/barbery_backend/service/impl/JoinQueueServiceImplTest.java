package com.barbery_backend.service.impl;

import com.barbery_backend.entity.Barber;
import com.barbery_backend.entity.CurrentQueue;
import com.barbery_backend.entity.Shop;
import com.barbery_backend.entity.User;
import com.barbery_backend.enums.EntryType;
import com.barbery_backend.enums.QueueStatus;
import com.barbery_backend.repository.BarberMenuRepository;
import com.barbery_backend.repository.BarberRepository;
import com.barbery_backend.repository.CurrentQueueRepository;
import com.barbery_backend.repository.DelayRepository;
import com.barbery_backend.repository.ProcessedRepository;
import com.barbery_backend.repository.ShopRepository;
import com.barbery_backend.repository.UserRepository;
import com.barbery_backend.service.DelayService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class JoinQueueServiceImplTest {

    private final CurrentQueueRepository currentQueueRepository = mock(CurrentQueueRepository.class);
    private final ShopRepository shopRepository = mock(ShopRepository.class);
    private final UserRepository userRepository = mock(UserRepository.class);
    private final BarberRepository barberRepository = mock(BarberRepository.class);
    private final BarberMenuRepository barberMenuRepository = mock(BarberMenuRepository.class);
    private final ProcessedRepository processedRepository = mock(ProcessedRepository.class);
    private final DelayService delayService = mock(DelayService.class);
    private final DelayRepository delayRepository = mock(DelayRepository.class);

    private final JoinQueueServiceImpl service = new JoinQueueServiceImpl(
            currentQueueRepository,
            shopRepository,
            userRepository,
            barberRepository,
            barberMenuRepository,
            processedRepository,
            delayService,
            delayRepository
    );

    @AfterEach
    void clearTransactionSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void stopServiceRetargetsDelayAndSchedulesNewHeadAfterCommit() {
        Shop shop = Shop.builder().id(1L).name("Shop").address("Address").build();
        Barber barber = Barber.builder()
                .id(2L)
                .name("Barber")
                .email("barber@example.com")
                .shop(shop)
                .build();
        User completedCustomer = User.builder().id(10L).name("Completed").build();
        User nextCustomer = User.builder().id(11L).name("Next").build();
        LocalDateTime serviceStartedAt = LocalDateTime.now().minusMinutes(20);

        CurrentQueue completedQueue = CurrentQueue.builder()
                .id(100L)
                .shop(shop)
                .barber(barber)
                .customer(completedCustomer)
                .queuePosition(1)
                .services("Haircut")
                .totalPrice(20)
                .totalDurationMinutes(20)
                .joinedAt(serviceStartedAt.minusMinutes(5))
                .estimatedStartTime(serviceStartedAt.minusMinutes(5))
                .serviceStartedAt(serviceStartedAt)
                .entryType(EntryType.WALK_IN)
                .status(QueueStatus.IN_SERVICE)
                .build();

        CurrentQueue nextQueue = CurrentQueue.builder()
                .id(101L)
                .shop(shop)
                .barber(barber)
                .customer(nextCustomer)
                .queuePosition(2)
                .services("Beard trim")
                .totalPrice(10)
                .totalDurationMinutes(15)
                .joinedAt(LocalDateTime.now().minusMinutes(10))
                .estimatedStartTime(LocalDateTime.now())
                .serviceStartedAt(null)
                .entryType(EntryType.WALK_IN)
                .status(QueueStatus.WAITING)
                .build();

        when(currentQueueRepository.findById(100L)).thenReturn(Optional.of(completedQueue));
        when(delayRepository.findByCurrentQueueId(100L)).thenReturn(Optional.empty());
        when(currentQueueRepository.findByShopIdAndBarberIdOrderByQueuePositionAsc(1L, 2L))
                .thenReturn(List.of(nextQueue));

        TransactionSynchronizationManager.initSynchronization();
        service.stopService(100L);

        assertEquals(1, nextQueue.getQueuePosition());
        verify(delayService).saveOrUpdateDelay(
                shop,
                barber,
                nextCustomer,
                nextQueue,
                nextQueue.getEstimatedStartTime()
        );
        verify(delayService, never()).delayStarter(any(), any(), any(), any());

        List<TransactionSynchronization> synchronizations =
                TransactionSynchronizationManager.getSynchronizations();
        synchronizations.forEach(TransactionSynchronization::afterCommit);

        verify(delayService).delayStarter(
                11L,
                2L,
                1L,
                nextQueue.getEstimatedStartTime()
        );
    }

    @Test
    void stopServiceDoesNotScheduleDelayWhenQueueIsEmpty() {
        Shop shop = Shop.builder().id(1L).name("Shop").address("Address").build();
        Barber barber = Barber.builder()
                .id(2L)
                .name("Barber")
                .email("barber@example.com")
                .shop(shop)
                .build();
        User customer = User.builder().id(10L).name("Completed").build();
        LocalDateTime serviceStartedAt = LocalDateTime.now().minusMinutes(20);
        CurrentQueue completedQueue = CurrentQueue.builder()
                .id(100L)
                .shop(shop)
                .barber(barber)
                .customer(customer)
                .queuePosition(1)
                .services("Haircut")
                .totalPrice(20)
                .totalDurationMinutes(20)
                .joinedAt(serviceStartedAt.minusMinutes(5))
                .estimatedStartTime(serviceStartedAt.minusMinutes(5))
                .serviceStartedAt(serviceStartedAt)
                .entryType(EntryType.WALK_IN)
                .status(QueueStatus.IN_SERVICE)
                .build();

        when(currentQueueRepository.findById(100L)).thenReturn(Optional.of(completedQueue));
        when(delayRepository.findByCurrentQueueId(100L)).thenReturn(Optional.empty());
        when(currentQueueRepository.findByShopIdAndBarberIdOrderByQueuePositionAsc(1L, 2L))
                .thenReturn(List.of());

        service.stopService(100L);

        verifyNoInteractions(delayService);
    }

    @Test
    void markNotPresentPromotesHeadAndSchedulesItsDelayAfterCommit() {
        Shop shop = Shop.builder().id(1L).name("Shop").address("Address").build();
        Barber barber = Barber.builder()
                .id(2L)
                .name("Barber")
                .email("barber@example.com")
                .shop(shop)
                .build();
        User skippedCustomer = User.builder().id(20L).name("Skipped").build();
        User promotedCustomer = User.builder().id(21L).name("Promoted").build();
        LocalDateTime joinedAt = LocalDateTime.now().minusMinutes(20);

        CurrentQueue skippedQueue = CurrentQueue.builder()
                .id(200L)
                .shop(shop)
                .barber(barber)
                .customer(skippedCustomer)
                .queuePosition(1)
                .services("Haircut")
                .totalPrice(20)
                .totalDurationMinutes(20)
                .joinedAt(joinedAt)
                .estimatedStartTime(joinedAt)
                .entryType(EntryType.WALK_IN)
                .status(QueueStatus.WAITING)
                .build();
        CurrentQueue promotedQueue = CurrentQueue.builder()
                .id(201L)
                .shop(shop)
                .barber(barber)
                .customer(promotedCustomer)
                .queuePosition(2)
                .services("Beard trim")
                .totalPrice(10)
                .totalDurationMinutes(15)
                .joinedAt(joinedAt.plusMinutes(1))
                .estimatedStartTime(joinedAt.plusMinutes(20))
                .entryType(EntryType.WALK_IN)
                .status(QueueStatus.WAITING)
                .build();

        when(currentQueueRepository.findById(200L)).thenReturn(Optional.of(skippedQueue));
        when(delayRepository.findByCurrentQueueId(200L)).thenReturn(Optional.empty());
        when(currentQueueRepository.findByShopIdAndBarberIdOrderByQueuePositionAsc(1L, 2L))
                .thenReturn(List.of(promotedQueue));

        TransactionSynchronizationManager.initSynchronization();
        service.markNotPresent(200L);

        assertEquals(1, promotedQueue.getQueuePosition());
        verify(delayService).saveOrUpdateDelay(
                shop,
                barber,
                promotedCustomer,
                promotedQueue,
                promotedQueue.getEstimatedStartTime()
        );
        verify(delayService, never()).delayStarter(any(), any(), any(), any());

        TransactionSynchronizationManager.getSynchronizations()
                .forEach(TransactionSynchronization::afterCommit);

        verify(delayService).delayStarter(
                21L,
                2L,
                1L,
                promotedQueue.getEstimatedStartTime()
        );
    }

    @Test
    void markNotPresentTurnsOffDelayWhenItRemovesTheOnlyQueueHead() {
        Shop shop = Shop.builder().id(1L).name("Shop").address("Address").build();
        Barber barber = Barber.builder()
                .id(2L)
                .name("Barber")
                .email("barber@example.com")
                .shop(shop)
                .build();
        User skippedCustomer = User.builder().id(30L).name("Skipped").build();
        LocalDateTime joinedAt = LocalDateTime.now().minusMinutes(5);
        CurrentQueue skippedQueue = CurrentQueue.builder()
                .id(300L)
                .shop(shop)
                .barber(barber)
                .customer(skippedCustomer)
                .queuePosition(1)
                .services("Haircut")
                .totalPrice(20)
                .totalDurationMinutes(20)
                .joinedAt(joinedAt)
                .estimatedStartTime(joinedAt)
                .entryType(EntryType.WALK_IN)
                .status(QueueStatus.WAITING)
                .build();

        when(currentQueueRepository.findById(300L)).thenReturn(Optional.of(skippedQueue));
        when(delayRepository.findByCurrentQueueId(300L)).thenReturn(Optional.empty());
        when(currentQueueRepository.findByShopIdAndBarberIdOrderByQueuePositionAsc(1L, 2L))
                .thenReturn(List.of());

        service.markNotPresent(300L);

        verify(delayService).markDelayOffForCustomer(30L, 2L, 1L);
        verify(delayService, never()).delayStarter(any(), any(), any(), any());
    }
}
