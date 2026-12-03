package com.barbery_backend.repository;

import com.barbery_backend.entity.Delay;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Optional;

@Repository
public interface DelayRepository extends JpaRepository<Delay, Long> {

    Optional<Delay> findByShopIdAndBarberId(
            Long shopId,
            Long barberId
    );

    Optional<Delay> findByCurrentQueueId(Long currentQueueId);

    Optional<Delay> findByCustomerIdAndBarberIdAndShopId(
            Long customerId,
            Long barberId,
            Long shopId
    );

    @Modifying
    @Query("""
            UPDATE Delay d
            SET d.delayStatus = 'OFF',
                d.triggerEndTime = :triggerEndTime
            WHERE d.customer.id = :customerId
              AND d.barber.id = :barberId
              AND d.shop.id = :shopId
            """)
    int markDelayOffForCustomer(
            @Param("customerId") Long customerId,
            @Param("barberId") Long barberId,
            @Param("shopId") Long shopId,
            @Param("triggerEndTime") LocalDateTime triggerEndTime
    );

}
