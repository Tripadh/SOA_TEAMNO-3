package com.apothecary.order.exception;

public class PaymentSignatureException extends RuntimeException {
    public PaymentSignatureException(String message) {
        super(message);
    }
}
