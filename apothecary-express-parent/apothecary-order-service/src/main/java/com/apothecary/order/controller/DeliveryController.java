package com.apothecary.order.controller;

import com.apothecary.order.dto.DeliveryCreateRequest;
import com.apothecary.order.dto.DeliveryResponse;
import com.apothecary.order.dto.DeliveryStatusUpdateRequest;
import com.apothecary.order.dto.DeliveryTrackingEventResponse;
import com.apothecary.order.exception.UnauthorizedOrderAccessException;
import com.apothecary.order.service.DeliveryService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/deliveries")
@RequiredArgsConstructor
public class DeliveryController {

    private final DeliveryService deliveryService;

    @PostMapping
    public ResponseEntity<DeliveryResponse> createDelivery(
            @RequestHeader("X-User-Role") String role,
            @Valid @RequestBody DeliveryCreateRequest request) {
        if (!"ADMIN".equals(role)) {
            throw new UnauthorizedOrderAccessException("Admin access required.");
        }
        return new ResponseEntity<>(deliveryService.createDelivery(request), HttpStatus.CREATED);
    }

    @PatchMapping("/order/{orderId}/status")
    public ResponseEntity<DeliveryResponse> updateDeliveryStatus(
            @PathVariable Long orderId,
            @RequestHeader("X-User-Role") String role,
            @Valid @RequestBody DeliveryStatusUpdateRequest request) {
        if (!"ADMIN".equals(role)) {
            throw new UnauthorizedOrderAccessException("Admin access required.");
        }
        return ResponseEntity.ok(deliveryService.updateDeliveryStatus(orderId, request));
    }

    @GetMapping("/order/{orderId}")
    public ResponseEntity<DeliveryResponse> getDeliveryByOrderId(
            @PathVariable Long orderId,
            @RequestHeader("X-User-Id") Long userId,
            @RequestHeader("X-User-Role") String role) {
        return ResponseEntity.ok(deliveryService.getDeliveryByOrderId(orderId, userId, role));
    }

    @GetMapping("/order/{orderId}/history")
    public ResponseEntity<List<DeliveryTrackingEventResponse>> getDeliveryHistory(
            @PathVariable Long orderId,
            @RequestHeader("X-User-Id") Long userId,
            @RequestHeader("X-User-Role") String role) {
        return ResponseEntity.ok(deliveryService.getDeliveryHistory(orderId, userId, role));
    }

    @GetMapping
    public ResponseEntity<List<DeliveryResponse>> getAllDeliveries(
            @RequestHeader("X-User-Role") String role) {
        if (!"ADMIN".equals(role)) {
            throw new UnauthorizedOrderAccessException("Admin access required.");
        }
        return ResponseEntity.ok(deliveryService.getAllDeliveries());
    }
}
