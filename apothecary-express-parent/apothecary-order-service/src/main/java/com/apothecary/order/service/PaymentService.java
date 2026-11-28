package com.apothecary.order.service;

import com.apothecary.order.client.MedicineClient;
import com.apothecary.order.dto.PaymentResponse;
import com.apothecary.order.dto.PaymentVerifyRequest;
import com.apothecary.order.entity.Order;
import com.apothecary.order.entity.OrderItem;
import com.apothecary.order.entity.OrderStatus;
import com.apothecary.order.entity.Payment;
import com.apothecary.order.entity.PaymentStatus;
import com.apothecary.order.exception.OrderNotFoundException;
import com.apothecary.order.exception.OrderStateException;
import com.apothecary.order.exception.PaymentNotFoundException;
import com.apothecary.order.exception.PaymentSignatureException;
import com.apothecary.order.exception.UnauthorizedOrderAccessException;
import com.apothecary.order.payment.PaymentGatewayClient;
import com.apothecary.order.repository.OrderRepository;
import com.apothecary.order.repository.PaymentRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
@Slf4j
public class PaymentService {

    private final PaymentRepository paymentRepository;
    private final OrderRepository orderRepository;
    private final PaymentGatewayClient paymentGatewayClient;
    private final MedicineClient medicineClient;
    private final ObjectMapper objectMapper;

    @Value("${app.payment.razorpay.currency:INR}")
    private String defaultCurrency = "INR";

    @Transactional
    public PaymentResponse initiatePayment(Long orderId, Long authenticatedUserId, String role) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException("Order not found with ID: " + orderId));

        enforceOwnership(order, authenticatedUserId, role);

        if (order.getOrderStatus() == OrderStatus.CANCELLED) {
            throw new OrderStateException("Cannot initiate payment for a cancelled order.");
        }
        if (order.getPaymentStatus() == PaymentStatus.SUCCESS || order.getOrderStatus() == OrderStatus.PAID) {
            throw new OrderStateException("Order is already paid.");
        }
        if (order.getTotalAmount() == null || order.getTotalAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new OrderStateException("Cannot initiate payment for an order with non-positive total amount.");
        }

        Payment existing = paymentRepository.findByOrderId(orderId).orElse(null);
        if (existing != null) {
            if (existing.getStatus() == PaymentStatus.SUCCESS) {
                throw new OrderStateException("Payment has already been completed for this order.");
            }
            if (existing.getStatus() == PaymentStatus.PENDING && existing.getGatewayOrderId() != null) {
                return mapToResponse(existing);
            }
        }

        String gatewayOrderId = paymentGatewayClient.createGatewayOrder(
                order.getOrderId(), order.getTotalAmount(), defaultCurrency);

        Payment payment = existing != null ? existing : Payment.builder()
                .orderId(order.getOrderId())
                .userId(order.getUserId())
                .amount(order.getTotalAmount())
                .currency(defaultCurrency)
                .build();

        payment.setGatewayName(paymentGatewayClient.getGatewayName());
        payment.setGatewayOrderId(gatewayOrderId);
        payment.setStatus(PaymentStatus.PENDING);
        payment.setFailureReason(null);

        order.setPaymentStatus(PaymentStatus.PENDING);
        if (order.getOrderStatus() == null || order.getOrderStatus() == OrderStatus.PENDING) {
            order.setOrderStatus(OrderStatus.PAYMENT_PENDING);
        }
        orderRepository.save(order);

        Payment saved = paymentRepository.save(payment);
        log.info("Initiated payment {} for order {}", saved.getPaymentId(), orderId);
        return mapToResponse(saved);
    }

    @Transactional
    public PaymentResponse verifyPayment(PaymentVerifyRequest request, Long authenticatedUserId, String role) {
        Order order = orderRepository.findById(request.getOrderId())
                .orElseThrow(() -> new OrderNotFoundException("Order not found with ID: " + request.getOrderId()));

        enforceOwnership(order, authenticatedUserId, role);

        Payment payment = paymentRepository.findByOrderId(request.getOrderId())
                .orElseThrow(() -> new PaymentNotFoundException("No payment initiated for order ID: " + request.getOrderId()));

        if (payment.getStatus() == PaymentStatus.SUCCESS) {
            if (request.getGatewayPaymentId().equals(payment.getGatewayPaymentId())) {
                return mapToResponse(payment);
            }
            throw new OrderStateException("Payment is already completed for this order.");
        }

        if (order.getOrderStatus() == OrderStatus.CANCELLED) {
            throw new OrderStateException("Cannot verify payment for a cancelled order.");
        }

        if (!request.getGatewayOrderId().equals(payment.getGatewayOrderId())) {
            throw new PaymentSignatureException("Gateway order ID does not match the initiated payment.");
        }

        boolean valid = paymentGatewayClient.verifyPaymentSignature(
                request.getGatewayOrderId(),
                request.getGatewayPaymentId(),
                request.getGatewaySignature());

        if (!valid) {
            throw new PaymentSignatureException("Invalid payment signature.");
        }

        return markPaymentSuccess(order, payment, request.getGatewayPaymentId(), request.getGatewaySignature());
    }

    @Transactional
    public PaymentResponse markPaymentFailed(Long orderId, Long authenticatedUserId, String role, String reason) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException("Order not found with ID: " + orderId));
        enforceOwnership(order, authenticatedUserId, role);

        Payment payment = paymentRepository.findByOrderId(orderId)
                .orElseThrow(() -> new PaymentNotFoundException("No payment initiated for order ID: " + orderId));

        if (payment.getStatus() == PaymentStatus.SUCCESS) {
            throw new OrderStateException("Cannot fail an already completed payment.");
        }

        payment.setStatus(PaymentStatus.FAILED);
        payment.setFailureReason(reason != null && !reason.isBlank() ? reason : "Payment failed at gateway.");
        Payment saved = paymentRepository.save(payment);

        releaseStockAndCancelOrder(order, PaymentStatus.FAILED);
        return mapToResponse(saved);
    }

    @Transactional
    public PaymentResponse cancelPayment(Long orderId, Long authenticatedUserId, String role) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException("Order not found with ID: " + orderId));
        enforceOwnership(order, authenticatedUserId, role);

        Payment payment = paymentRepository.findByOrderId(orderId)
                .orElseThrow(() -> new PaymentNotFoundException("No payment initiated for order ID: " + orderId));

        if (payment.getStatus() == PaymentStatus.SUCCESS) {
            throw new OrderStateException("Cannot cancel a completed payment.");
        }
        if (payment.getStatus() == PaymentStatus.CANCELLED) {
            return mapToResponse(payment);
        }

        payment.setStatus(PaymentStatus.CANCELLED);
        payment.setFailureReason("Payment cancelled by user.");
        Payment saved = paymentRepository.save(payment);

        releaseStockAndCancelOrder(order, PaymentStatus.CANCELLED);
        return mapToResponse(saved);
    }

    public PaymentResponse getPaymentByOrderId(Long orderId, Long authenticatedUserId, String role) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException("Order not found with ID: " + orderId));
        enforceOwnership(order, authenticatedUserId, role);

        Payment payment = paymentRepository.findByOrderId(orderId)
                .orElseThrow(() -> new PaymentNotFoundException("No payment found for order ID: " + orderId));
        return mapToResponse(payment);
    }

    @Transactional
    public void handleWebhook(String rawPayload, String signatureHeader) {
        if (!paymentGatewayClient.verifyWebhookSignature(rawPayload, signatureHeader)) {
            throw new PaymentSignatureException("Invalid webhook signature.");
        }

        try {
            JsonNode root = objectMapper.readTree(rawPayload);
            String event = root.path("event").asText("");
            JsonNode paymentEntity = root.path("payload").path("payment").path("entity");
            String gatewayOrderId = paymentEntity.path("order_id").asText("");
            String gatewayPaymentId = paymentEntity.path("id").asText("");

            if (gatewayOrderId.isEmpty()) {
                log.warn("Webhook event {} missing gateway order_id", event);
                return;
            }

            Payment payment = paymentRepository.findByGatewayOrderId(gatewayOrderId)
                    .orElseThrow(() -> new PaymentNotFoundException("Payment not found for gateway order: " + gatewayOrderId));
            Order order = orderRepository.findById(payment.getOrderId())
                    .orElseThrow(() -> new OrderNotFoundException("Order not found with ID: " + payment.getOrderId()));

            if ("payment.captured".equals(event) || "order.paid".equals(event)) {
                if (payment.getStatus() == PaymentStatus.SUCCESS) {
                    log.info("Ignoring duplicate webhook for already paid order {}", order.getOrderId());
                    return;
                }
                if (order.getOrderStatus() == OrderStatus.CANCELLED) {
                    log.warn("Ignoring payment.captured webhook for cancelled order {}", order.getOrderId());
                    return;
                }
                markPaymentSuccess(order, payment, gatewayPaymentId, signatureHeader);
            } else if ("payment.failed".equals(event)) {
                if (payment.getStatus() == PaymentStatus.SUCCESS || payment.getStatus() == PaymentStatus.FAILED) {
                    return;
                }
                String reason = paymentEntity.path("error_description").asText("Payment failed at gateway.");
                payment.setStatus(PaymentStatus.FAILED);
                payment.setFailureReason(reason);
                paymentRepository.save(payment);
                releaseStockAndCancelOrder(order, PaymentStatus.FAILED);
            }
        } catch (PaymentNotFoundException | OrderNotFoundException | PaymentSignatureException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("Failed to process payment webhook", ex);
            throw new IllegalArgumentException("Invalid webhook payload.");
        }
    }

    private PaymentResponse markPaymentSuccess(Order order, Payment payment, String gatewayPaymentId, String signature) {
        payment.setGatewayPaymentId(gatewayPaymentId);
        payment.setGatewaySignature(signature);
        payment.setStatus(PaymentStatus.SUCCESS);
        payment.setFailureReason(null);
        payment.setPaidAt(LocalDateTime.now());
        Payment saved = paymentRepository.save(payment);

        order.setPaymentStatus(PaymentStatus.SUCCESS);
        order.setOrderStatus(OrderStatus.PAID);
        orderRepository.save(order);

        log.info("Payment {} verified for order {}", saved.getPaymentId(), order.getOrderId());
        return mapToResponse(saved);
    }

    private void releaseStockAndCancelOrder(Order order, PaymentStatus finalPaymentStatus) {
        order.setPaymentStatus(finalPaymentStatus);
        if (order.getOrderStatus() != OrderStatus.CANCELLED) {
            for (OrderItem item : order.getOrderItems()) {
                try {
                    medicineClient.restoreStock(item.getMedicineId(), item.getQuantity());
                } catch (Exception ex) {
                    log.error("Failed to restore stock for medicine {} on order {}", item.getMedicineId(), order.getOrderId(), ex);
                }
            }
            order.setOrderStatus(OrderStatus.CANCELLED);
        }
        orderRepository.save(order);
    }

    private void enforceOwnership(Order order, Long authenticatedUserId, String role) {
        if (!"ADMIN".equals(role) && !order.getUserId().equals(authenticatedUserId)) {
            throw new UnauthorizedOrderAccessException("You are not authorized to access payment for this order.");
        }
    }

    private PaymentResponse mapToResponse(Payment payment) {
        return PaymentResponse.builder()
                .paymentId(payment.getPaymentId())
                .orderId(payment.getOrderId())
                .userId(payment.getUserId())
                .gatewayName(payment.getGatewayName())
                .gatewayOrderId(payment.getGatewayOrderId())
                .gatewayPaymentId(payment.getGatewayPaymentId())
                .gatewayKeyId(paymentGatewayClient.getPublicKeyId())
                .amount(payment.getAmount())
                .currency(payment.getCurrency())
                .status(payment.getStatus())
                .failureReason(payment.getFailureReason())
                .paidAt(payment.getPaidAt())
                .createdAt(payment.getCreatedAt())
                .updatedAt(payment.getUpdatedAt())
                .build();
    }
}
