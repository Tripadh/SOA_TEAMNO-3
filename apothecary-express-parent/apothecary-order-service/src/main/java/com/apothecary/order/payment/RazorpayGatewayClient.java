package com.apothecary.order.payment;

import com.apothecary.order.exception.PaymentGatewayException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;

@Component
@Slf4j
public class RazorpayGatewayClient implements PaymentGatewayClient {

    private static final String RAZORPAY_ORDERS_URL = "https://api.razorpay.com/v1/orders";

    private final String keyId;
    private final String keySecret;
    private final String webhookSecret;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public RazorpayGatewayClient(
            @Value("${app.payment.razorpay.key-id:}") String keyId,
            @Value("${app.payment.razorpay.key-secret:}") String keySecret,
            @Value("${app.payment.razorpay.webhook-secret:}") String webhookSecret,
            ObjectMapper objectMapper) {
        this.keyId = keyId == null ? "" : keyId.trim();
        this.keySecret = keySecret == null ? "" : keySecret.trim();
        this.webhookSecret = webhookSecret == null ? "" : webhookSecret.trim();
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    @PostConstruct
    void logConfigurationStatus() {
        if (keyId.isEmpty() || keySecret.isEmpty()) {
            log.warn("Razorpay test credentials (RAZORPAY_KEY_ID / RAZORPAY_KEY_SECRET) are not configured. Payment initiation will return 503.");
        } else {
            String maskedKeyId = keyId.length() > 8 ? keyId.substring(0, 8) + "***" : "***";
            log.info("Razorpay gateway configured in test/sandbox mode (keyId={})", maskedKeyId);
        }
    }

    @Override
    public String getGatewayName() {
        return "RAZORPAY";
    }

    @Override
    public String getPublicKeyId() {
        return keyId;
    }

    @Override
    public String createGatewayOrder(Long orderId, BigDecimal amount, String currency) {
        if (keyId.isEmpty() || keySecret.isEmpty()) {
            throw new PaymentGatewayException(
                    "Razorpay test credentials (RAZORPAY_KEY_ID / RAZORPAY_KEY_SECRET) are not configured.");
        }

        long amountInSubunits = amount.multiply(BigDecimal.valueOf(100)).longValueExact();
        try {
            String requestBody = objectMapper.writeValueAsString(Map.of(
                    "amount", amountInSubunits,
                    "currency", currency,
                    "receipt", "apothecary_order_" + orderId,
                    "notes", Map.of("orderId", String.valueOf(orderId))
            ));

            String basicAuth = Base64.getEncoder().encodeToString(
                    (keyId + ":" + keySecret).getBytes(StandardCharsets.UTF_8));

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(RAZORPAY_ORDERS_URL))
                    .timeout(Duration.ofSeconds(15))
                    .header("Authorization", "Basic " + basicAuth)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                log.error("Razorpay order creation failed with status {}: {}", response.statusCode(), response.body());
                throw new PaymentGatewayException("Payment gateway rejected order creation (HTTP " + response.statusCode() + ").");
            }

            JsonNode root = objectMapper.readTree(response.body());
            String gatewayOrderId = root.path("id").asText("");
            if (gatewayOrderId.isEmpty()) {
                throw new PaymentGatewayException("Payment gateway returned an invalid order response.");
            }
            return gatewayOrderId;
        } catch (PaymentGatewayException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("Error communicating with Razorpay", ex);
            throw new PaymentGatewayException("Unable to communicate with Razorpay sandbox.");
        }
    }

    @Override
    public boolean verifyPaymentSignature(String gatewayOrderId, String gatewayPaymentId, String signature) {
        if (keySecret.isEmpty() || gatewayOrderId == null || gatewayPaymentId == null || signature == null) {
            return false;
        }
        String payload = gatewayOrderId + "|" + gatewayPaymentId;
        return verifyHmacSha256(payload, keySecret, signature);
    }

    @Override
    public boolean verifyWebhookSignature(String payload, String signature) {
        String secret = webhookSecret.isEmpty() ? keySecret : webhookSecret;
        if (secret.isEmpty() || payload == null || signature == null) {
            return false;
        }
        return verifyHmacSha256(payload, secret, signature);
    }

    private boolean verifyHmacSha256(String data, String secret, String providedHexSignature) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            SecretKeySpec secretKeySpec = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
            mac.init(secretKeySpec);
            byte[] hash = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            String expectedHex = bytesToHex(hash);
            return MessageDigest.isEqual(
                    expectedHex.getBytes(StandardCharsets.UTF_8),
                    providedHexSignature.trim().toLowerCase().getBytes(StandardCharsets.UTF_8));
        } catch (Exception ex) {
            log.error("Failed to compute HMAC-SHA256 signature", ex);
            return false;
        }
    }

    private String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}
