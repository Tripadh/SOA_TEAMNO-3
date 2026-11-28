package com.apothecary.order.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "deliveries")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Delivery {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long deliveryId;

    @Column(nullable = false, unique = true)
    private Long orderId;

    @Column(nullable = false)
    private Long userId;

    @Column(nullable = false)
    private String recipientName;

    private String recipientPhone;

    @Column(nullable = false, length = 500)
    private String deliveryAddress;

    @Column(nullable = false, unique = true)
    private String trackingNumber;

    @Column(nullable = false)
    private String courierPartner;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private DeliveryStatus deliveryStatus;

    private LocalDateTime estimatedDeliveryAt;

    private LocalDateTime shippedAt;

    private LocalDateTime deliveredAt;

    @Column(length = 500)
    private String notes;

    @CreationTimestamp
    @Column(updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    private LocalDateTime updatedAt;

    @OneToMany(mappedBy = "delivery", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("occurredAt ASC")
    @Builder.Default
    private List<DeliveryTrackingEvent> trackingHistory = new ArrayList<>();

    public void addTrackingEvent(DeliveryStatus status, String notes, String location) {
        DeliveryTrackingEvent event = DeliveryTrackingEvent.builder()
                .delivery(this)
                .status(status)
                .notes(notes)
                .location(location)
                .occurredAt(LocalDateTime.now())
                .build();
        this.trackingHistory.add(event);
    }
}
