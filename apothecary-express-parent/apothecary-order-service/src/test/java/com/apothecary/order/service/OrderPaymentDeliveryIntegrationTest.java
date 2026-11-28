package com.apothecary.order.service;

import com.apothecary.order.client.MedicineClient;
import com.apothecary.order.payment.RazorpayGatewayClient;
import com.apothecary.order.repository.DeliveryRepository;
import com.apothecary.order.repository.OrderRepository;
import com.apothecary.order.repository.PaymentRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;

import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "eureka.client.enabled=false",
        "app.payment.razorpay.key-id=rzp_test_integration",
        "app.payment.razorpay.key-secret=integration_secret_key",
        "app.payment.razorpay.webhook-secret=integration_webhook_secret"
})
class OrderPaymentDeliveryIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private DeliveryRepository deliveryRepository;

    @MockBean
    private MedicineClient medicineClient;

    @SpyBean
    private RazorpayGatewayClient razorpayGatewayClient;

    @BeforeEach
    void setUp() {
        deliveryRepository.deleteAll();
        paymentRepository.deleteAll();
        orderRepository.deleteAll();

        MedicineClient.MedicineDto medicine = new MedicineClient.MedicineDto();
        medicine.setMedicineId(1L);
        medicine.setName("Paracetamol 500mg");
        medicine.setPrice(new BigDecimal("50.00"));
        when(medicineClient.getMedicineById(1L)).thenReturn(medicine);
        doNothing().when(medicineClient).reserveStock(1L, 2);
        doNothing().when(medicineClient).restoreStock(1L, 2);
    }

    @Test
    void fullOrderToPaymentToDeliveryWorkflowMaintainsConsistency() throws Exception {
        // 1. Customer creates order (reserves stock once)
        String orderBody = """
                {
                  "items": [{"medicineId": 1, "quantity": 2}],
                  "recipientName": "Priya Sharma",
                  "recipientPhone": "9876543210",
                  "shippingAddress": "42 MG Road, Bengaluru"
                }
                """;
        MvcResult createResult = mockMvc.perform(post("/api/orders")
                        .header("X-User-Id", "10")
                        .header("X-User-Role", "USER")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.orderStatus", is("PAYMENT_PENDING")))
                .andExpect(jsonPath("$.paymentStatus", is("CREATED")))
                .andReturn();

        JsonNode createdOrder = objectMapper.readTree(createResult.getResponse().getContentAsString());
        long orderId = createdOrder.get("orderId").asLong();
        verify(medicineClient, times(1)).reserveStock(1L, 2);

        // 2. Unpaid order cannot be shipped
        String createDeliveryBody = String.format("""
                {"orderId": %d, "courierPartner": "BlueDart Express"}
                """, orderId);
        mockMvc.perform(post("/api/deliveries")
                        .header("X-User-Id", "1")
                        .header("X-User-Role", "ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createDeliveryBody))
                .andExpect(status().isConflict());

        // 3. Another user cannot initiate payment
        mockMvc.perform(post("/api/payments/initiate")
                        .header("X-User-Id", "99")
                        .header("X-User-Role", "USER")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("{\"orderId\": %d}", orderId)))
                .andExpect(status().isForbidden());

        // 4. Owner initiates payment
        doReturn("order_rzp_int_" + orderId)
                .when(razorpayGatewayClient)
                .createGatewayOrder(orderId, new BigDecimal("100.00"), "INR");

        mockMvc.perform(post("/api/payments/initiate")
                        .header("X-User-Id", "10")
                        .header("X-User-Role", "USER")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("{\"orderId\": %d}", orderId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("PENDING")))
                .andExpect(jsonPath("$.gatewayOrderId", is("order_rzp_int_" + orderId)));

        // 5. Verify valid payment signature
        String gatewayOrderId = "order_rzp_int_" + orderId;
        String gatewayPaymentId = "pay_rzp_int_001";
        String signature = hmacSha256(gatewayOrderId + "|" + gatewayPaymentId, "integration_secret_key");

        String verifyBody = String.format("""
                {
                  "orderId": %d,
                  "gatewayOrderId": "%s",
                  "gatewayPaymentId": "%s",
                  "gatewaySignature": "%s"
                }
                """, orderId, gatewayOrderId, gatewayPaymentId, signature);

        mockMvc.perform(post("/api/payments/verify")
                        .header("X-User-Id", "10")
                        .header("X-User-Role", "USER")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(verifyBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("SUCCESS")));

        // 6. Repeated webhook callback is idempotent
        String webhookPayload = String.format(
                "{\"event\":\"payment.captured\",\"payload\":{\"payment\":{\"entity\":{\"id\":\"%s\",\"order_id\":\"%s\"}}}}",
                gatewayPaymentId, gatewayOrderId);
        String webhookSig = hmacSha256(webhookPayload, "integration_webhook_secret");
        mockMvc.perform(post("/api/payments/webhook")
                        .header("X-Razorpay-Signature", webhookSig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(webhookPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("processed")));
        assertEquals(1, paymentRepository.count());

        // 7. Non-admin cannot create shipment
        mockMvc.perform(post("/api/deliveries")
                        .header("X-User-Id", "10")
                        .header("X-User-Role", "USER")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createDeliveryBody))
                .andExpect(status().isForbidden());

        // 8. Admin creates shipment once; duplicate rejected
        mockMvc.perform(post("/api/deliveries")
                        .header("X-User-Id", "1")
                        .header("X-User-Role", "ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createDeliveryBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.deliveryStatus", is("PROCESSING")))
                .andExpect(jsonPath("$.recipientName", is("Priya Sharma")));

        mockMvc.perform(post("/api/deliveries")
                        .header("X-User-Id", "1")
                        .header("X-User-Role", "ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createDeliveryBody))
                .andExpect(status().isConflict());
        assertEquals(1, deliveryRepository.count());

        // 9. Admin advances delivery through valid transitions; invalid jump rejected
        mockMvc.perform(patch("/api/deliveries/order/" + orderId + "/status")
                        .header("X-User-Id", "1")
                        .header("X-User-Role", "ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DELIVERED\"}"))
                .andExpect(status().isConflict());

        for (String next : new String[]{"PACKED", "SHIPPED", "OUT_FOR_DELIVERY", "DELIVERED"}) {
            mockMvc.perform(patch("/api/deliveries/order/" + orderId + "/status")
                            .header("X-User-Id", "1")
                            .header("X-User-Role", "ADMIN")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"status\":\"" + next + "\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.deliveryStatus", is(next)));
        }

        // 10. Customer can view own delivery & timestamped tracking history; other user is forbidden
        mockMvc.perform(get("/api/deliveries/order/" + orderId)
                        .header("X-User-Id", "10")
                        .header("X-User-Role", "USER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deliveryStatus", is("DELIVERED")))
                .andExpect(jsonPath("$.trackingHistory.length()", is(5)));

        mockMvc.perform(get("/api/deliveries/order/" + orderId + "/history")
                        .header("X-User-Id", "10")
                        .header("X-User-Role", "USER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()", is(5)))
                .andExpect(jsonPath("$[0].status", is("PROCESSING")))
                .andExpect(jsonPath("$[4].status", is("DELIVERED")));

        mockMvc.perform(get("/api/deliveries/order/" + orderId)
                        .header("X-User-Id", "99")
                        .header("X-User-Role", "USER"))
                .andExpect(status().isForbidden());

        // Stock was reserved once and never erroneously restored
        verify(medicineClient, times(1)).reserveStock(1L, 2);
        verify(medicineClient, never()).restoreStock(anyLong(), anyInt());
    }

    @Test
    void invalidOrderPayloadAndDownstreamUnavailableReturnStructuredErrors() throws Exception {
        mockMvc.perform(post("/api/orders")
                        .header("X-User-Id", "10")
                        .header("X-User-Role", "USER")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\": []}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", is("VALIDATION_FAILED")));

        feign.FeignException.ServiceUnavailable unavailable = mock(feign.FeignException.ServiceUnavailable.class);
        when(medicineClient.getMedicineById(1L)).thenThrow(unavailable);

        mockMvc.perform(post("/api/orders")
                        .header("X-User-Id", "10")
                        .header("X-User-Role", "USER")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\": [{\"medicineId\": 1, \"quantity\": 1}]}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error", is("DOWNSTREAM_SERVICE_UNAVAILABLE")));
    }

    @Test
    void invalidSignatureAndPaymentFailureKeepOrderUnshippableAndRestoreStock() throws Exception {
        MvcResult createResult = mockMvc.perform(post("/api/orders")
                        .header("X-User-Id", "10")
                        .header("X-User-Role", "USER")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\": [{\"medicineId\": 1, \"quantity\": 2}]}"))
                .andExpect(status().isCreated())
                .andReturn();
        long orderId = objectMapper.readTree(createResult.getResponse().getContentAsString()).get("orderId").asLong();

        doReturn("order_rzp_fail_" + orderId)
                .when(razorpayGatewayClient)
                .createGatewayOrder(orderId, new BigDecimal("100.00"), "INR");

        mockMvc.perform(post("/api/payments/initiate")
                        .header("X-User-Id", "10")
                        .header("X-User-Role", "USER")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("{\"orderId\": %d}", orderId)))
                .andExpect(status().isOk());

        // Tampered signature rejected
        mockMvc.perform(post("/api/payments/verify")
                        .header("X-User-Id", "10")
                        .header("X-User-Role", "USER")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("""
                                {
                                  "orderId": %d,
                                  "gatewayOrderId": "order_rzp_fail_%d",
                                  "gatewayPaymentId": "pay_bad",
                                  "gatewaySignature": "bad_sig"
                                }
                                """, orderId, orderId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", is("INVALID_PAYMENT_SIGNATURE")));

        // Mark payment failed -> stock restored, order cancelled, shipment blocked
        mockMvc.perform(post("/api/payments/" + orderId + "/fail")
                        .header("X-User-Id", "10")
                        .header("X-User-Role", "USER")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"Bank declined\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("FAILED")));

        verify(medicineClient, times(1)).restoreStock(1L, 2);

        mockMvc.perform(post("/api/deliveries")
                        .header("X-User-Id", "1")
                        .header("X-User-Role", "ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("{\"orderId\": %d, \"courierPartner\": \"BlueDart\"}", orderId)))
                .andExpect(status().isConflict());
    }

    private String hmacSha256(String data, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] hash = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(hash.length * 2);
        for (byte b : hash) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}
