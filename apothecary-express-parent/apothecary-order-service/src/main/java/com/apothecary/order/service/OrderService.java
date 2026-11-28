package com.apothecary.order.service;

import com.apothecary.order.client.MedicineClient;
import com.apothecary.order.dto.*;
import com.apothecary.order.entity.DeliveryStatus;
import com.apothecary.order.entity.Order;
import com.apothecary.order.entity.OrderItem;
import com.apothecary.order.entity.OrderStatus;
import com.apothecary.order.entity.PaymentStatus;
import com.apothecary.order.exception.OrderNotFoundException;
import com.apothecary.order.exception.OrderStateException;
import com.apothecary.order.exception.UnauthorizedOrderAccessException;
import com.apothecary.order.repository.DeliveryRepository;
import com.apothecary.order.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class OrderService {

    private final OrderRepository orderRepository;
    private final DeliveryRepository deliveryRepository;
    private final MedicineClient medicineClient;

    @Transactional
    public OrderResponse createOrder(Long userId, OrderRequest request) {
        log.info("Creating order for user ID: {}", userId);

        Order order = Order.builder()
                .userId(userId)
                .orderStatus(OrderStatus.PAYMENT_PENDING)
                .paymentStatus(PaymentStatus.CREATED)
                .recipientName(request.getRecipientName())
                .recipientPhone(request.getRecipientPhone())
                .shippingAddress(request.getShippingAddress())
                .totalAmount(BigDecimal.ZERO)
                .build();

        BigDecimal totalAmount = BigDecimal.ZERO;
        List<OrderItemRequest> successfullyReservedItems = new ArrayList<>();

        try {
            for (OrderItemRequest itemRequest : request.getItems()) {
                // 1. Get Medicine Info
                MedicineClient.MedicineDto medicine = medicineClient.getMedicineById(itemRequest.getMedicineId());

                // 2. Reserve Stock
                medicineClient.reserveStock(itemRequest.getMedicineId(), itemRequest.getQuantity());
                successfullyReservedItems.add(itemRequest);

                // 3. Calculate Subtotal
                BigDecimal subtotal = medicine.getPrice().multiply(BigDecimal.valueOf(itemRequest.getQuantity()));
                totalAmount = totalAmount.add(subtotal);

                // 4. Create OrderItem
                OrderItem orderItem = OrderItem.builder()
                        .medicineId(medicine.getMedicineId())
                        .medicineName(medicine.getName())
                        .unitPrice(medicine.getPrice())
                        .quantity(itemRequest.getQuantity())
                        .subtotal(subtotal)
                        .build();

                order.addOrderItem(orderItem);
            }

            order.setTotalAmount(totalAmount);
            Order savedOrder = orderRepository.save(order);
            log.info("Order successfully created with ID: {}", savedOrder.getOrderId());
            return mapToResponse(savedOrder);
        } catch (RuntimeException e) {
            log.error("Error during order creation, reverting {} successfully reserved items",
                    successfullyReservedItems.size(), e);
            for (OrderItemRequest reservedItem : successfullyReservedItems) {
                try {
                    medicineClient.restoreStock(reservedItem.getMedicineId(), reservedItem.getQuantity());
                } catch (Exception ex) {
                    log.error("Failed to restore stock for medicine ID: {} during compensation",
                            reservedItem.getMedicineId(), ex);
                }
            }
            throw e;
        }
    }

    public OrderResponse getOrderById(Long orderId, Long authenticatedUserId, String role) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException("Order not found with ID: " + orderId));

        if (!role.equals("ADMIN") && !order.getUserId().equals(authenticatedUserId)) {
            throw new UnauthorizedOrderAccessException("You are not authorized to view this order.");
        }

        return mapToResponse(order);
    }

    public List<OrderResponse> getMyOrders(Long authenticatedUserId) {
        return orderRepository.findByUserId(authenticatedUserId).stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    public List<OrderResponse> getAllOrders() {
        return orderRepository.findAllByOrderByCreatedAtDesc().stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    @Transactional
    public OrderResponse cancelOrder(Long orderId, Long authenticatedUserId, String role) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException("Order not found with ID: " + orderId));

        if (!"ADMIN".equals(role) && !order.getUserId().equals(authenticatedUserId)) {
            throw new UnauthorizedOrderAccessException("You are not authorized to cancel this order.");
        }

        if (order.getOrderStatus() == OrderStatus.CANCELLED) {
            throw new OrderStateException("Order is already cancelled.");
        }

        if (order.getOrderStatus() == OrderStatus.SHIPPED
                || order.getOrderStatus() == OrderStatus.OUT_FOR_DELIVERY
                || order.getOrderStatus() == OrderStatus.DELIVERED) {
            throw new OrderStateException("Order cannot be cancelled once it has been shipped.");
        }

        cancelLinkedDeliveryIfEligible(orderId, order);
        restoreReservedStock(order);
        if (order.getPaymentStatus() == PaymentStatus.CREATED || order.getPaymentStatus() == PaymentStatus.PENDING) {
            order.setPaymentStatus(PaymentStatus.CANCELLED);
        }
        order.setOrderStatus(OrderStatus.CANCELLED);
        Order savedOrder = orderRepository.save(order);
        log.info("Order {} cancelled and stock restored", orderId);

        return mapToResponse(savedOrder);
    }

    @Transactional
    public OrderResponse updateOrderStatus(Long orderId, OrderStatus status) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException("Order not found with ID: " + orderId));

        if (status == OrderStatus.PAID && order.getPaymentStatus() != PaymentStatus.SUCCESS) {
            throw new OrderStateException("Order cannot be marked PAID without verified payment.");
        }

        if ((status == OrderStatus.PROCESSING || status == OrderStatus.PACKED
                || status == OrderStatus.SHIPPED || status == OrderStatus.OUT_FOR_DELIVERY
                || status == OrderStatus.DELIVERED)
                && order.getPaymentStatus() != PaymentStatus.SUCCESS) {
            throw new OrderStateException("Cannot advance fulfillment before payment is completed.");
        }

        if ((status == OrderStatus.PENDING || status == OrderStatus.PAYMENT_PENDING || status == OrderStatus.PAID)
                && (order.getOrderStatus() == OrderStatus.SHIPPED
                || order.getOrderStatus() == OrderStatus.OUT_FOR_DELIVERY
                || order.getOrderStatus() == OrderStatus.DELIVERED)) {
            throw new OrderStateException("Cannot revert order status after shipment has been dispatched.");
        }

        if (status == OrderStatus.CANCELLED && order.getOrderStatus() != OrderStatus.CANCELLED) {
            if (order.getOrderStatus() == OrderStatus.SHIPPED
                    || order.getOrderStatus() == OrderStatus.OUT_FOR_DELIVERY
                    || order.getOrderStatus() == OrderStatus.DELIVERED) {
                throw new OrderStateException("Order cannot be cancelled once it has been shipped.");
            }
            cancelLinkedDeliveryIfEligible(orderId, order);
            restoreReservedStock(order);
            if (order.getPaymentStatus() == PaymentStatus.CREATED || order.getPaymentStatus() == PaymentStatus.PENDING) {
                order.setPaymentStatus(PaymentStatus.CANCELLED);
            }
        }

        order.setOrderStatus(status);
        Order savedOrder = orderRepository.save(order);
        
        return mapToResponse(savedOrder);
    }

    private void cancelLinkedDeliveryIfEligible(Long orderId, Order order) {
        if (deliveryRepository == null) {
            return;
        }
        deliveryRepository.findByOrderId(orderId).ifPresent(delivery -> {
            DeliveryStatus ds = delivery.getDeliveryStatus();
            if (ds == DeliveryStatus.SHIPPED || ds == DeliveryStatus.OUT_FOR_DELIVERY
                    || ds == DeliveryStatus.DELIVERED || ds == DeliveryStatus.RETURNED) {
                throw new OrderStateException("Order cannot be cancelled once shipment is " + ds + ".");
            }
            if (ds != DeliveryStatus.CANCELLED) {
                delivery.setDeliveryStatus(DeliveryStatus.CANCELLED);
                delivery.addTrackingEvent(DeliveryStatus.CANCELLED, "Order cancelled; shipment cancelled", null);
                deliveryRepository.save(delivery);
                order.setDeliveryStatus(DeliveryStatus.CANCELLED);
            }
        });
    }

    private void restoreReservedStock(Order order) {
        for (OrderItem item : order.getOrderItems()) {
            try {
                medicineClient.restoreStock(item.getMedicineId(), item.getQuantity());
            } catch (Exception ex) {
                log.error("Failed to restore stock for medicine ID: {} while cancelling order {}",
                        item.getMedicineId(), order.getOrderId(), ex);
            }
        }
    }

    private OrderResponse mapToResponse(Order order) {
        List<OrderItemResponse> itemResponses = order.getOrderItems().stream()
                .map(item -> OrderItemResponse.builder()
                        .orderItemId(item.getOrderItemId())
                        .medicineId(item.getMedicineId())
                        .medicineName(item.getMedicineName())
                        .unitPrice(item.getUnitPrice())
                        .quantity(item.getQuantity())
                        .subtotal(item.getSubtotal())
                        .build())
                .collect(Collectors.toList());

        return OrderResponse.builder()
                .orderId(order.getOrderId())
                .userId(order.getUserId())
                .totalAmount(order.getTotalAmount())
                .orderStatus(order.getOrderStatus())
                .paymentStatus(order.getPaymentStatus())
                .deliveryStatus(order.getDeliveryStatus())
                .recipientName(order.getRecipientName())
                .recipientPhone(order.getRecipientPhone())
                .shippingAddress(order.getShippingAddress())
                .createdAt(order.getCreatedAt())
                .updatedAt(order.getUpdatedAt())
                .items(itemResponses)
                .build();
    }
}
