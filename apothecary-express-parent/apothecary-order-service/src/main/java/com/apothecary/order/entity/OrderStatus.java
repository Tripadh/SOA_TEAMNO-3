package com.apothecary.order.entity;

public enum OrderStatus {
    PENDING,
    PAYMENT_PENDING,
    PAID,
    CONFIRMED,
    PROCESSING,
    PACKED,
    SHIPPED,
    OUT_FOR_DELIVERY,
    DELIVERED,
    CANCELLED
}
