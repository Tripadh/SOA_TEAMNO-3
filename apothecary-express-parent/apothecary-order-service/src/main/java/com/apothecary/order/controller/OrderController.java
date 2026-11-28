package com.apothecary.order.controller;

import com.apothecary.order.dto.OrderRequest;
import com.apothecary.order.dto.OrderResponse;
import com.apothecary.order.dto.OrderStatusUpdateRequest;
import com.apothecary.order.exception.UnauthorizedOrderAccessException;
import com.apothecary.order.service.OrderService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;

    @PostMapping
    public ResponseEntity<OrderResponse> createOrder(
            @RequestHeader("X-User-Id") Long userId,
            @Valid @RequestBody OrderRequest request) {
        return new ResponseEntity<>(orderService.createOrder(userId, request), HttpStatus.CREATED);
    }

    @GetMapping("/{id}")
    public ResponseEntity<OrderResponse> getOrderById(
            @PathVariable Long id,
            @RequestHeader("X-User-Id") Long userId,
            @RequestHeader("X-User-Role") String role) {
        return ResponseEntity.ok(orderService.getOrderById(id, userId, role));
    }

    @GetMapping("/my")
    public ResponseEntity<List<OrderResponse>> getMyOrders(
            @RequestHeader("X-User-Id") Long userId) {
        return ResponseEntity.ok(orderService.getMyOrders(userId));
    }

    @GetMapping
    public ResponseEntity<List<OrderResponse>> getAllOrders(
            @RequestHeader("X-User-Role") String role) {
        if (!"ADMIN".equals(role)) {
            throw new UnauthorizedOrderAccessException("Admin access required.");
        }
        return ResponseEntity.ok(orderService.getAllOrders());
    }

    @PostMapping("/{id}/cancel")
    public ResponseEntity<OrderResponse> cancelOrder(
            @PathVariable Long id,
            @RequestHeader("X-User-Id") Long userId,
            @RequestHeader("X-User-Role") String role) {
        return ResponseEntity.ok(orderService.cancelOrder(id, userId, role));
    }

    @PatchMapping("/{id}/status")
    public ResponseEntity<OrderResponse> updateOrderStatus(
            @PathVariable Long id,
            @RequestHeader("X-User-Role") String role,
            @Valid @RequestBody OrderStatusUpdateRequest request) {
        if (!"ADMIN".equals(role)) {
            throw new UnauthorizedOrderAccessException("Admin access required.");
        }
        return ResponseEntity.ok(orderService.updateOrderStatus(id, request.getStatus()));
    }
}
