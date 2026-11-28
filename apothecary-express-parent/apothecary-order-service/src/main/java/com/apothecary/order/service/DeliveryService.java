package com.apothecary.order.service;

import com.apothecary.order.client.MedicineClient;
import com.apothecary.order.dto.DeliveryCreateRequest;
import com.apothecary.order.dto.DeliveryResponse;
import com.apothecary.order.dto.DeliveryStatusUpdateRequest;
import com.apothecary.order.dto.DeliveryTrackingEventResponse;
import com.apothecary.order.entity.Delivery;
import com.apothecary.order.entity.DeliveryStatus;
import com.apothecary.order.entity.DeliveryTrackingEvent;
import com.apothecary.order.entity.Order;
import com.apothecary.order.entity.OrderItem;
import com.apothecary.order.entity.OrderStatus;
import com.apothecary.order.entity.PaymentStatus;
import com.apothecary.order.exception.DeliveryNotFoundException;
import com.apothecary.order.exception.OrderNotFoundException;
import com.apothecary.order.exception.OrderStateException;
import com.apothecary.order.exception.UnauthorizedOrderAccessException;
import com.apothecary.order.repository.DeliveryRepository;
import com.apothecary.order.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class DeliveryService {

    private static final Map<DeliveryStatus, Set<DeliveryStatus>> ALLOWED_TRANSITIONS = new EnumMap<>(DeliveryStatus.class);

    static {
        ALLOWED_TRANSITIONS.put(DeliveryStatus.PROCESSING, EnumSet.of(
                DeliveryStatus.PACKED, DeliveryStatus.CANCELLED, DeliveryStatus.DELIVERY_FAILED));
        ALLOWED_TRANSITIONS.put(DeliveryStatus.PACKED, EnumSet.of(
                DeliveryStatus.SHIPPED, DeliveryStatus.CANCELLED, DeliveryStatus.DELIVERY_FAILED));
        ALLOWED_TRANSITIONS.put(DeliveryStatus.SHIPPED, EnumSet.of(
                DeliveryStatus.OUT_FOR_DELIVERY, DeliveryStatus.DELIVERY_FAILED, DeliveryStatus.RETURNED));
        ALLOWED_TRANSITIONS.put(DeliveryStatus.OUT_FOR_DELIVERY, EnumSet.of(
                DeliveryStatus.DELIVERED, DeliveryStatus.DELIVERY_FAILED, DeliveryStatus.RETURNED));
        ALLOWED_TRANSITIONS.put(DeliveryStatus.DELIVERY_FAILED, EnumSet.of(
                DeliveryStatus.PROCESSING, DeliveryStatus.OUT_FOR_DELIVERY, DeliveryStatus.RETURNED, DeliveryStatus.CANCELLED));
        ALLOWED_TRANSITIONS.put(DeliveryStatus.DELIVERED, EnumSet.of(DeliveryStatus.RETURNED));
        ALLOWED_TRANSITIONS.put(DeliveryStatus.CANCELLED, EnumSet.noneOf(DeliveryStatus.class));
        ALLOWED_TRANSITIONS.put(DeliveryStatus.RETURNED, EnumSet.noneOf(DeliveryStatus.class));
    }

    private final DeliveryRepository deliveryRepository;
    private final OrderRepository orderRepository;
    private final MedicineClient medicineClient;

    @Transactional
    public DeliveryResponse createDelivery(DeliveryCreateRequest request) {
        Order order = orderRepository.findById(request.getOrderId())
                .orElseThrow(() -> new OrderNotFoundException("Order not found with ID: " + request.getOrderId()));

        if (order.getOrderStatus() == OrderStatus.CANCELLED) {
            throw new OrderStateException("Cannot create shipment for a cancelled order.");
        }
        if (order.getPaymentStatus() != PaymentStatus.SUCCESS) {
            throw new OrderStateException("Cannot create shipment before payment is completed.");
        }
        if (deliveryRepository.existsByOrderId(request.getOrderId())) {
            throw new OrderStateException("Shipment already exists for order ID: " + request.getOrderId());
        }

        String recipientName = firstNonBlank(request.getRecipientName(), order.getRecipientName(), "Customer #" + order.getUserId());
        String recipientPhone = firstNonBlank(request.getRecipientPhone(), order.getRecipientPhone(), null);
        String address = firstNonBlank(request.getDeliveryAddress(), order.getShippingAddress(), "On-file delivery address");
        String tracking = firstNonBlank(request.getTrackingNumber(), null,
                "APX-" + order.getOrderId() + "-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase());

        if (deliveryRepository.existsByTrackingNumber(tracking)) {
            throw new OrderStateException("Tracking number already exists: " + tracking);
        }

        Delivery delivery = Delivery.builder()
                .orderId(order.getOrderId())
                .userId(order.getUserId())
                .recipientName(recipientName)
                .recipientPhone(recipientPhone)
                .deliveryAddress(address)
                .courierPartner(request.getCourierPartner().trim())
                .trackingNumber(tracking)
                .deliveryStatus(DeliveryStatus.PROCESSING)
                .estimatedDeliveryAt(request.getEstimatedDeliveryAt() != null
                        ? request.getEstimatedDeliveryAt()
                        : LocalDateTime.now().plusDays(3))
                .notes(request.getNotes())
                .build();

        delivery.addTrackingEvent(
                DeliveryStatus.PROCESSING,
                firstNonBlank(request.getNotes(), null, "Shipment created and queued for processing"),
                "Apothecary Fulfillment Center"
        );

        Delivery saved = deliveryRepository.save(delivery);

        order.setDeliveryStatus(DeliveryStatus.PROCESSING);
        order.setOrderStatus(OrderStatus.PROCESSING);
        orderRepository.save(order);

        log.info("Created delivery {} for order {} with tracking {}", saved.getDeliveryId(), order.getOrderId(), tracking);
        return mapToResponse(saved);
    }

    @Transactional
    public DeliveryResponse updateDeliveryStatus(Long orderId, DeliveryStatusUpdateRequest request) {
        Delivery delivery = deliveryRepository.findByOrderId(orderId)
                .orElseThrow(() -> new DeliveryNotFoundException("Delivery not found for order ID: " + orderId));
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException("Order not found with ID: " + orderId));

        DeliveryStatus currentStatus = delivery.getDeliveryStatus();
        DeliveryStatus targetStatus = request.getStatus();

        if (currentStatus == targetStatus) {
            return mapToResponse(delivery);
        }

        Set<DeliveryStatus> allowed = ALLOWED_TRANSITIONS.getOrDefault(currentStatus, EnumSet.noneOf(DeliveryStatus.class));
        if (!allowed.contains(targetStatus)) {
            throw new OrderStateException("Invalid delivery status transition from " + currentStatus + " to " + targetStatus + ".");
        }

        delivery.setDeliveryStatus(targetStatus);
        if (request.getTrackingNumber() != null && !request.getTrackingNumber().isBlank()) {
            String trimmedTracking = request.getTrackingNumber().trim();
            if (!trimmedTracking.equals(delivery.getTrackingNumber())
                    && deliveryRepository.existsByTrackingNumber(trimmedTracking)) {
                throw new OrderStateException("Tracking number already exists: " + trimmedTracking);
            }
            delivery.setTrackingNumber(trimmedTracking);
        }
        if (request.getCourierPartner() != null && !request.getCourierPartner().isBlank()) {
            delivery.setCourierPartner(request.getCourierPartner().trim());
        }
        if (request.getNotes() != null) {
            delivery.setNotes(request.getNotes());
        }

        if (targetStatus == DeliveryStatus.SHIPPED && delivery.getShippedAt() == null) {
            delivery.setShippedAt(LocalDateTime.now());
        } else if (targetStatus == DeliveryStatus.DELIVERED && delivery.getDeliveredAt() == null) {
            delivery.setDeliveredAt(LocalDateTime.now());
        }

        delivery.addTrackingEvent(
                targetStatus,
                firstNonBlank(request.getNotes(), null, "Status updated from " + currentStatus + " to " + targetStatus),
                firstNonBlank(request.getLocation(), null, null)
        );

        Delivery saved = deliveryRepository.save(delivery);

        order.setDeliveryStatus(targetStatus);
        syncOrderStatusFromDelivery(order, currentStatus, targetStatus);
        orderRepository.save(order);

        return mapToResponse(saved);
    }

    @Transactional(readOnly = true)
    public DeliveryResponse getDeliveryByOrderId(Long orderId, Long authenticatedUserId, String role) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException("Order not found with ID: " + orderId));

        if (!"ADMIN".equals(role) && !order.getUserId().equals(authenticatedUserId)) {
            throw new UnauthorizedOrderAccessException("You are not authorized to view delivery for this order.");
        }

        Delivery delivery = deliveryRepository.findByOrderId(orderId)
                .orElseThrow(() -> new DeliveryNotFoundException("Delivery not found for order ID: " + orderId));
        return mapToResponse(delivery);
    }

    @Transactional(readOnly = true)
    public List<DeliveryTrackingEventResponse> getDeliveryHistory(Long orderId, Long authenticatedUserId, String role) {
        return getDeliveryByOrderId(orderId, authenticatedUserId, role).getTrackingHistory();
    }

    @Transactional(readOnly = true)
    public List<DeliveryResponse> getAllDeliveries() {
        return deliveryRepository.findAllByOrderByCreatedAtDesc().stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    private void syncOrderStatusFromDelivery(Order order, DeliveryStatus previousStatus, DeliveryStatus newStatus) {
        switch (newStatus) {
            case PROCESSING -> order.setOrderStatus(OrderStatus.PROCESSING);
            case PACKED -> order.setOrderStatus(OrderStatus.PACKED);
            case SHIPPED -> order.setOrderStatus(OrderStatus.SHIPPED);
            case OUT_FOR_DELIVERY -> order.setOrderStatus(OrderStatus.OUT_FOR_DELIVERY);
            case DELIVERED -> order.setOrderStatus(OrderStatus.DELIVERED);
            case CANCELLED -> {
                if (previousStatus == DeliveryStatus.PROCESSING || previousStatus == DeliveryStatus.PACKED
                        || previousStatus == DeliveryStatus.DELIVERY_FAILED) {
                    if (order.getOrderStatus() != OrderStatus.CANCELLED) {
                        for (OrderItem item : order.getOrderItems()) {
                            try {
                                medicineClient.restoreStock(item.getMedicineId(), item.getQuantity());
                            } catch (Exception ex) {
                                log.error("Failed to restore stock for medicine {} when cancelling delivery {}",
                                        item.getMedicineId(), order.getOrderId(), ex);
                            }
                        }
                        order.setOrderStatus(OrderStatus.CANCELLED);
                    }
                }
            }
            default -> {
                // DELIVERY_FAILED / RETURNED keep overall order status intact while deliveryStatus reflects state
            }
        }
    }

    private String firstNonBlank(String primary, String secondary, String fallback) {
        if (primary != null && !primary.isBlank()) return primary.trim();
        if (secondary != null && !secondary.isBlank()) return secondary.trim();
        return fallback;
    }

    private DeliveryResponse mapToResponse(Delivery delivery) {
        List<DeliveryTrackingEventResponse> history = delivery.getTrackingHistory() == null
                ? List.of()
                : delivery.getTrackingHistory().stream()
                .map(this::mapEventToResponse)
                .collect(Collectors.toList());

        return DeliveryResponse.builder()
                .deliveryId(delivery.getDeliveryId())
                .orderId(delivery.getOrderId())
                .userId(delivery.getUserId())
                .recipientName(delivery.getRecipientName())
                .recipientPhone(delivery.getRecipientPhone())
                .deliveryAddress(delivery.getDeliveryAddress())
                .trackingNumber(delivery.getTrackingNumber())
                .courierPartner(delivery.getCourierPartner())
                .deliveryStatus(delivery.getDeliveryStatus())
                .estimatedDeliveryAt(delivery.getEstimatedDeliveryAt())
                .shippedAt(delivery.getShippedAt())
                .deliveredAt(delivery.getDeliveredAt())
                .notes(delivery.getNotes())
                .createdAt(delivery.getCreatedAt())
                .updatedAt(delivery.getUpdatedAt())
                .trackingHistory(history)
                .build();
    }

    private DeliveryTrackingEventResponse mapEventToResponse(DeliveryTrackingEvent event) {
        return DeliveryTrackingEventResponse.builder()
                .eventId(event.getEventId())
                .status(event.getStatus())
                .notes(event.getNotes())
                .location(event.getLocation())
                .occurredAt(event.getOccurredAt())
                .build();
    }
}
