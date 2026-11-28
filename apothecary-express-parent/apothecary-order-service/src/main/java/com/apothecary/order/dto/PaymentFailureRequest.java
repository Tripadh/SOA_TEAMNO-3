package com.apothecary.order.dto;

import lombok.Data;

@Data
public class PaymentFailureRequest {
    private String reason;
}
