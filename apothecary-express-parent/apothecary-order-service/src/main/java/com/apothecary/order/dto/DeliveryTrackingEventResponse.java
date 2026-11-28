package com.apothecary.order.dto;

import com.apothecary.order.entity.DeliveryStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DeliveryTrackingEventResponse {
    private Long eventId;
    private DeliveryStatus status;
    private String notes;
    private String location;
    private LocalDateTime occurredAt;
}
