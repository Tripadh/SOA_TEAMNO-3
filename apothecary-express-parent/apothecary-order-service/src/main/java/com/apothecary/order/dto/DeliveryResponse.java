package com.apothecary.order.dto;

import com.apothecary.order.entity.DeliveryStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DeliveryResponse {
    private Long deliveryId;
    private Long orderId;
    private Long userId;
    private String recipientName;
    private String recipientPhone;
    private String deliveryAddress;
    private String trackingNumber;
    private String courierPartner;
    private DeliveryStatus deliveryStatus;
    private LocalDateTime estimatedDeliveryAt;
    private LocalDateTime shippedAt;
    private LocalDateTime deliveredAt;
    private String notes;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private List<DeliveryTrackingEventResponse> trackingHistory;
}
