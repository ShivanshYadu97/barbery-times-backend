package com.barbery_backend.repository;

import com.barbery_backend.entity.Processed;
import com.barbery_backend.entity.ProcessedStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;

public interface ProcessedRepository extends JpaRepository<Processed, Long> {

    List<Processed> findByShopIdOrderByServiceCompletedAtDesc(Long shopId);

    long countByBarberIdAndStatusAndServiceCompletedAtGreaterThanEqualAndServiceCompletedAtLessThan(
            Long barberId,
            ProcessedStatus status,
            LocalDateTime startOfDay,
            LocalDateTime startOfNextDay
    );

}
