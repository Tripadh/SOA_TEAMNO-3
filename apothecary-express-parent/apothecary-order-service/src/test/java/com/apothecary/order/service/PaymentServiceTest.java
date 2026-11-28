package com.apothecary.order.service;

import com.apothecary.order.client.MedicineClient;
import com.apothecary.order.dto.PaymentResponse;
import com.apothecary.order.dto.PaymentVerifyRequest;
import com.apothecary.order.entity.Order;
import com.apothecary.order.entity.OrderItem;
import com.apothecary.order.entity.OrderStatus;
import com.apothecary.order.entity.Payment;
import com.apothecary.order.entity.PaymentStatus;
import com.apothecary.order.exception.OrderStateException;
import com.apothecary.order.exception.PaymentSignatureException;
import com.apothecary.order.exception.UnauthorizedOrderAccessException;
import com.apothecary.order.payment.PaymentGatewayClient;
import com.apothecary.order.payment.RazorpayGatewayClient;
import com.apothecary.order.repository.OrderRepository;
import com.apothecary.order.repository.PaymentRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    private static final String TEST_SECRET = "test_razorpay_secret_123";
    private static final String TEST_WEBHOOK_SECRET = "test_webhook_secret_456";

    @Mock
    private PaymentRepository paymentRepository;
    @Mock
    private OrderRepository orderRepository;
    @Mock
    private MedicineClient medicineClient;

    private PaymentGatewayClient gatewayClient;
    private PaymentService paymentService;
    private Order unpaidOrder;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = new ObjectMapper();
        gatewayClient = spy(new RazorpayGatewayClient("rzp_test_key123", TEST_SECRET, TEST_WEBHOOK_SECRET, objectMapper));
        paymentService = new PaymentService(paymentRepository, orderRepository, gatewayClient, medicineClient, objectMapper);

        unpaidOrder = Order.builder()
                .orderId(10L)
                .userId(1L)
                .totalAmount(new BigDecimal("150.00"))
                .orderStatus(OrderStatus.PAYMENT_PENDING)
                .paymentStatus(PaymentStatus.CREATED)
                .build();
        unpaidOrder.addOrderItem(OrderItem.builder()
                .orderItemId(1L)
                .medicineId(5L)
                .medicineName("Paracetamol")
                .unitPrice(new BigDecimal("50.00"))
                .quantity(3)
                .subtotal(new BigDecimal("150.00"))
                .build());
    }

    @Test
    void testInitiatePaymentForAuthorizedUser() {
        when(orderRepository.findById(10L)).thenReturn(Optional.of(unpaidOrder));
        when(paymentRepository.findByOrderId(10L)).thenReturn(Optional.empty());
        doReturn("order_rzp_123").when(gatewayClient).createGatewayOrder(10L, new BigDecimal("150.00"), "INR");
        when(paymentRepository.save(any(Payment.class))).thenAnswer(inv -> {
            Payment p = inv.getArgument(0);
            p.setPaymentId(100L);
            return p;
        });

        PaymentResponse response = paymentService.initiatePayment(10L, 1L, "USER");

        assertEquals(PaymentStatus.PENDING, response.getStatus());
        assertEquals("order_rzp_123", response.getGatewayOrderId());
        assertEquals("rzp_test_key123", response.getGatewayKeyId());
        assertEquals(PaymentStatus.PENDING, unpaidOrder.getPaymentStatus());
    }

    @Test
    void testRejectPaymentInitiationForOtherUser() {
        when(orderRepository.findById(10L)).thenReturn(Optional.of(unpaidOrder));

        assertThrows(UnauthorizedOrderAccessException.class,
                () -> paymentService.initiatePayment(10L, 2L, "USER"));
        verify(paymentRepository, never()).save(any());
    }

    @Test
    void testVerifyValidPaymentSignature() throws Exception {
        Payment pending = Payment.builder()
                .paymentId(100L)
                .orderId(10L)
                .userId(1L)
                .gatewayName("RAZORPAY")
                .gatewayOrderId("order_rzp_123")
                .amount(new BigDecimal("150.00"))
                .currency("INR")
                .status(PaymentStatus.PENDING)
                .build();

        when(orderRepository.findById(10L)).thenReturn(Optional.of(unpaidOrder));
        when(paymentRepository.findByOrderId(10L)).thenReturn(Optional.of(pending));
        when(paymentRepository.save(any(Payment.class))).thenAnswer(inv -> inv.getArgument(0));

        PaymentVerifyRequest req = new PaymentVerifyRequest();
        req.setOrderId(10L);
        req.setGatewayOrderId("order_rzp_123");
        req.setGatewayPaymentId("pay_rzp_999");
        req.setGatewaySignature(hmacSha256("order_rzp_123|pay_rzp_999", TEST_SECRET));

        PaymentResponse response = paymentService.verifyPayment(req, 1L, "USER");

        assertEquals(PaymentStatus.SUCCESS, response.getStatus());
        assertEquals(OrderStatus.PAID, unpaidOrder.getOrderStatus());
        assertEquals(PaymentStatus.SUCCESS, unpaidOrder.getPaymentStatus());
    }

    @Test
    void testRejectInvalidPaymentSignature() {
        Payment pending = Payment.builder()
                .paymentId(100L)
                .orderId(10L)
                .userId(1L)
                .gatewayOrderId("order_rzp_123")
                .status(PaymentStatus.PENDING)
                .build();

        when(orderRepository.findById(10L)).thenReturn(Optional.of(unpaidOrder));
        when(paymentRepository.findByOrderId(10L)).thenReturn(Optional.of(pending));

        PaymentVerifyRequest req = new PaymentVerifyRequest();
        req.setOrderId(10L);
        req.setGatewayOrderId("order_rzp_123");
        req.setGatewayPaymentId("pay_rzp_999");
        req.setGatewaySignature("deadbeef_invalid_signature");

        assertThrows(PaymentSignatureException.class, () -> paymentService.verifyPayment(req, 1L, "USER"));
        assertNotEquals(OrderStatus.PAID, unpaidOrder.getOrderStatus());
    }

    @Test
    void testPaymentFailureReleasesStockAndCancelsOrder() {
        Payment pending = Payment.builder()
                .paymentId(100L)
                .orderId(10L)
                .userId(1L)
                .gatewayOrderId("order_rzp_123")
                .status(PaymentStatus.PENDING)
                .build();

        when(orderRepository.findById(10L)).thenReturn(Optional.of(unpaidOrder));
        when(paymentRepository.findByOrderId(10L)).thenReturn(Optional.of(pending));
        when(paymentRepository.save(any(Payment.class))).thenAnswer(inv -> inv.getArgument(0));

        PaymentResponse response = paymentService.markPaymentFailed(10L, 1L, "USER", "Card declined");

        assertEquals(PaymentStatus.FAILED, response.getStatus());
        assertEquals(OrderStatus.CANCELLED, unpaidOrder.getOrderStatus());
        verify(medicineClient, times(1)).restoreStock(5L, 3);
    }

    @Test
    void testWebhookIsIdempotentForAlreadyPaidOrder() throws Exception {
        String payload = "{\"event\":\"payment.captured\",\"payload\":{\"payment\":{\"entity\":{\"id\":\"pay_1\",\"order_id\":\"order_rzp_123\"}}}}";
        String sig = hmacSha256(payload, TEST_WEBHOOK_SECRET);

        Payment alreadyPaid = Payment.builder()
                .paymentId(100L)
                .orderId(10L)
                .userId(1L)
                .gatewayOrderId("order_rzp_123")
                .gatewayPaymentId("pay_1")
                .status(PaymentStatus.SUCCESS)
                .build();
        unpaidOrder.setOrderStatus(OrderStatus.PAID);
        unpaidOrder.setPaymentStatus(PaymentStatus.SUCCESS);

        when(paymentRepository.findByGatewayOrderId("order_rzp_123")).thenReturn(Optional.of(alreadyPaid));
        when(orderRepository.findById(10L)).thenReturn(Optional.of(unpaidOrder));

        paymentService.handleWebhook(payload, sig);

        verify(paymentRepository, never()).save(any());
        verify(orderRepository, never()).save(any());
    }

    @Test
    void testCannotInitiatePaymentForPaidOrder() {
        unpaidOrder.setPaymentStatus(PaymentStatus.SUCCESS);
        unpaidOrder.setOrderStatus(OrderStatus.PAID);
        when(orderRepository.findById(10L)).thenReturn(Optional.of(unpaidOrder));

        assertThrows(OrderStateException.class, () -> paymentService.initiatePayment(10L, 1L, "USER"));
    }

    @Test
    void testCancelPaymentReleasesStockAndCancelsOrder() {
        Payment pending = Payment.builder()
                .paymentId(100L)
                .orderId(10L)
                .userId(1L)
                .gatewayOrderId("order_rzp_123")
                .status(PaymentStatus.PENDING)
                .build();

        when(orderRepository.findById(10L)).thenReturn(Optional.of(unpaidOrder));
        when(paymentRepository.findByOrderId(10L)).thenReturn(Optional.of(pending));
        when(paymentRepository.save(any(Payment.class))).thenAnswer(inv -> inv.getArgument(0));

        PaymentResponse response = paymentService.cancelPayment(10L, 1L, "USER");

        assertEquals(PaymentStatus.CANCELLED, response.getStatus());
        assertEquals(OrderStatus.CANCELLED, unpaidOrder.getOrderStatus());
        verify(medicineClient, times(1)).restoreStock(5L, 3);
    }

    @Test
    void testRejectVerifyPaymentForCancelledOrder() throws Exception {
        unpaidOrder.setOrderStatus(OrderStatus.CANCELLED);
        Payment cancelled = Payment.builder()
                .paymentId(100L)
                .orderId(10L)
                .userId(1L)
                .gatewayOrderId("order_rzp_123")
                .status(PaymentStatus.CANCELLED)
                .build();

        when(orderRepository.findById(10L)).thenReturn(Optional.of(unpaidOrder));
        when(paymentRepository.findByOrderId(10L)).thenReturn(Optional.of(cancelled));

        PaymentVerifyRequest req = new PaymentVerifyRequest();
        req.setOrderId(10L);
        req.setGatewayOrderId("order_rzp_123");
        req.setGatewayPaymentId("pay_rzp_999");
        req.setGatewaySignature(hmacSha256("order_rzp_123|pay_rzp_999", TEST_SECRET));

        assertThrows(OrderStateException.class, () -> paymentService.verifyPayment(req, 1L, "USER"));
    }

    private String hmacSha256(String data, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] hash = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        for (byte b : hash) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}
