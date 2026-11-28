package com.apothecary.order.controller;

import com.apothecary.order.dto.PaymentFailureRequest;
import com.apothecary.order.dto.PaymentInitiateRequest;
import com.apothecary.order.dto.PaymentResponse;
import com.apothecary.order.dto.PaymentVerifyRequest;
import com.apothecary.order.service.PaymentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/payments")
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentService paymentService;

    @PostMapping("/initiate")
    public ResponseEntity<PaymentResponse> initiatePayment(
            @RequestHeader("X-User-Id") Long userId,
            @RequestHeader("X-User-Role") String role,
            @Valid @RequestBody PaymentInitiateRequest request) {
        return ResponseEntity.ok(paymentService.initiatePayment(request.getOrderId(), userId, role));
    }

    @PostMapping("/verify")
    public ResponseEntity<PaymentResponse> verifyPayment(
            @RequestHeader("X-User-Id") Long userId,
            @RequestHeader("X-User-Role") String role,
            @Valid @RequestBody PaymentVerifyRequest request) {
        return ResponseEntity.ok(paymentService.verifyPayment(request, userId, role));
    }

    @PostMapping("/{orderId}/fail")
    public ResponseEntity<PaymentResponse> failPayment(
            @PathVariable Long orderId,
            @RequestHeader("X-User-Id") Long userId,
            @RequestHeader("X-User-Role") String role,
            @RequestBody(required = false) PaymentFailureRequest request) {
        String reason = request != null ? request.getReason() : null;
        return ResponseEntity.ok(paymentService.markPaymentFailed(orderId, userId, role, reason));
    }

    @PostMapping("/{orderId}/cancel")
    public ResponseEntity<PaymentResponse> cancelPayment(
            @PathVariable Long orderId,
            @RequestHeader("X-User-Id") Long userId,
            @RequestHeader("X-User-Role") String role) {
        return ResponseEntity.ok(paymentService.cancelPayment(orderId, userId, role));
    }

    @GetMapping("/order/{orderId}")
    public ResponseEntity<PaymentResponse> getPaymentByOrderId(
            @PathVariable Long orderId,
            @RequestHeader("X-User-Id") Long userId,
            @RequestHeader("X-User-Role") String role) {
        return ResponseEntity.ok(paymentService.getPaymentByOrderId(orderId, userId, role));
    }

    @PostMapping("/webhook")
    public ResponseEntity<Map<String, String>> handleWebhook(
            @RequestHeader(value = "X-Razorpay-Signature", required = false) String signature,
            @RequestBody String rawPayload) {
        paymentService.handleWebhook(rawPayload, signature);
        return ResponseEntity.ok(Map.of("status", "processed"));
    }
}
