package com.apothecary.order.repository;

import com.apothecary.order.entity.Delivery;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface DeliveryRepository extends JpaRepository<Delivery, Long> {
    Optional<Delivery> findByOrderId(Long orderId);
    List<Delivery> findAllByOrderByCreatedAtDesc();
    boolean existsByOrderId(Long orderId);
    boolean existsByTrackingNumber(String trackingNumber);
}
