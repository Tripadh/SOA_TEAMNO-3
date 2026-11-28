package com.apothecary.order.payment;

import java.math.BigDecimal;

public interface PaymentGatewayClient {

    String getGatewayName();

    String getPublicKeyId();

    String createGatewayOrder(Long orderId, BigDecimal amount, String currency);

    boolean verifyPaymentSignature(String gatewayOrderId, String gatewayPaymentId, String signature);

    boolean verifyWebhookSignature(String payload, String signature);
}
