package com.barbery_backend.service.impl;

import com.barbery_backend.entity.Barber;
import com.barbery_backend.entity.Shop;
import com.barbery_backend.entity.ProcessedStatus;
import com.barbery_backend.dto.BarberStatusResponse;
import com.barbery_backend.repository.BarberRepository;
import com.barbery_backend.repository.ProcessedRepository;
import com.barbery_backend.repository.ShopRepository;
import com.barbery_backend.service.BarberService;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class BarberServiceImpl implements BarberService {

    private final BarberRepository barberRepository;
    private final ShopRepository shopRepository;
    private final ProcessedRepository processedRepository;

    public BarberServiceImpl(
            BarberRepository barberRepository,
            ShopRepository shopRepository,
            ProcessedRepository processedRepository
    ) {
        this.barberRepository = barberRepository;
        this.shopRepository = shopRepository;
        this.processedRepository = processedRepository;
    }


    @Override
    public Barber createBarber(Long shopId, Barber barber) {

        Shop shop = shopRepository.findById(shopId)
                .orElseThrow(() ->
                        new RuntimeException("Shop not found")
                );

        barber.setShop(shop);

        // New barber always starts with shift OFF
        barber.setShiftActive(false);

        return barberRepository.save(barber);
    }


    @Override
    public List<Barber> getBarbersByShop(Long shopId) {

        return barberRepository.findByShopId(shopId);
    }


    @Override
    public List<BarberStatusResponse> getBarberStatusByShop(Long shopId) {

        LocalDate today = LocalDate.now();
        LocalDateTime startOfDay = today.atStartOfDay();
        LocalDateTime startOfNextDay = today.plusDays(1).atStartOfDay();

        return barberRepository.findByShopId(shopId).stream()
                .map(barber -> new BarberStatusResponse(
                        barber.getId(),
                        barber.getName(),
                        barber.getEmail(),
                        barber.getPhone(),
                        barber.isActive(),
                        barber.isShiftActive(),
                        barber.getShiftStartedAt(),
                        processedRepository
                                .countByBarberIdAndStatusAndServiceCompletedAtGreaterThanEqualAndServiceCompletedAtLessThan(
                                        barber.getId(),
                                        ProcessedStatus.COMPLETED,
                                        startOfDay,
                                        startOfNextDay
                                ),
                        barber.isShiftActive() ? "On-Shift" : "Off-Shift"
                ))
                .toList();
    }


    @Override
    public Barber getBarberById(Long barberId) {

        return barberRepository.findById(barberId)
                .orElseThrow(() ->
                        new RuntimeException("Barber not found")
                );
    }


    @Override
    public Barber updateBarber(
            Long barberId,
            Barber barberDetails
    ) {

        Barber existingBarber = barberRepository.findById(barberId)
                .orElseThrow(() ->
                        new RuntimeException("Barber not found")
                );

        existingBarber.setName(barberDetails.getName());
        existingBarber.setEmail(barberDetails.getEmail());
        existingBarber.setPhone(barberDetails.getPhone());
        existingBarber.setActive(barberDetails.isActive());

        // If barber becomes inactive,
        // shift must also be OFF.
        if (!barberDetails.isActive()) {
            existingBarber.setShiftActive(false);
            existingBarber.setShiftStartedAt(null);
        }

        return barberRepository.save(existingBarber);
    }


    @Override
    public void deleteBarber(Long barberId) {

        Barber barber = barberRepository.findById(barberId)
                .orElseThrow(() ->
                        new RuntimeException("Barber not found")
                );

        // Soft delete / deactivate
        barber.setActive(false);

        // Inactive barber cannot remain on shift
        barber.setShiftActive(false);
        barber.setShiftStartedAt(null);

        barberRepository.save(barber);
    }


    @Override
    public Barber updateShiftStatus(
            Long barberId,
            boolean shiftActive
    ) {

        Barber barber = barberRepository.findById(barberId)
                .orElseThrow(() ->
                        new RuntimeException("Barber not found")
                );

        // Inactive barber cannot start shift
        if (!barber.isActive() && shiftActive) {
            throw new RuntimeException(
                    "Inactive barber cannot start shift"
            );
        }

        // Shop must be open to start shift
        if (!barber.getShop().isOpen() && shiftActive) {
            throw new RuntimeException(
                    "Shop is closed"
            );
        }

        if (shiftActive && !barber.isShiftActive()) {
            barber.setShiftStartedAt(LocalDateTime.now());
        } else if (!shiftActive) {
            barber.setShiftStartedAt(null);
        }

        barber.setShiftActive(shiftActive);

        return barberRepository.save(barber);
    }


    @Override
    public List<Barber> getBarbersForCustomer(Long shopId) {

        Shop shop = shopRepository.findById(shopId)
                .orElseThrow(() ->
                        new RuntimeException("Shop not found")
                );

        // Shop closed → customer gets no barber list
        if (!shop.isOpen()) {
            return List.of();
        }

        // Shop open → return ALL barbers
        // Active + Inactive
        return barberRepository.findByShopId(shopId);
    }

}
