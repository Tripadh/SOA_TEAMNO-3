package com.apothecary.order.dto;

import com.apothecary.order.entity.DeliveryStatus;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class DeliveryStatusUpdateRequest {
    @NotNull(message = "Delivery status is required")
    private DeliveryStatus status;

    private String trackingNumber;
    private String courierPartner;
    private String notes;
    private String location;
}
