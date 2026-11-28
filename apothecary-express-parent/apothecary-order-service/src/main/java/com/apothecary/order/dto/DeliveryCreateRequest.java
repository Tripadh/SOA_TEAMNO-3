package com.apothecary.order.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class DeliveryCreateRequest {
    @NotNull(message = "Order ID is required")
    private Long orderId;

    private String recipientName;
    private String recipientPhone;
    private String deliveryAddress;

    @NotBlank(message = "Courier partner is required")
    private String courierPartner;

    private String trackingNumber;
    private LocalDateTime estimatedDeliveryAt;
    private String notes;
}
