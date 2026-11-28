package com.apothecary.gateway;

import com.sun.net.httpserver.HttpServer;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.util.Date;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "eureka.client.enabled=false",
        "spring.cloud.discovery.enabled=false"
})
class GatewayRoutingIntegrationTest {

    private static final String SECRET = "404E635266556A586E3272357538782F413F4428472B4B6250645367566B5970";

    private static HttpServer downstreamStub;
    private static int stubPort;
    private static final AtomicReference<String> lastPath = new AtomicReference<>();
    private static final AtomicReference<String> lastUserId = new AtomicReference<>();
    private static final AtomicReference<String> lastUserRole = new AtomicReference<>();

    @Autowired
    private WebTestClient webTestClient;

    @BeforeAll
    static void startStubServer() throws IOException {
        downstreamStub = HttpServer.create(new InetSocketAddress(0), 0);
        stubPort = downstreamStub.getAddress().getPort();
        downstreamStub.createContext("/", exchange -> {
            lastPath.set(exchange.getRequestURI().getPath());
            lastUserId.set(exchange.getRequestHeaders().getFirst("X-User-Id"));
            lastUserRole.set(exchange.getRequestHeaders().getFirst("X-User-Role"));
            byte[] response = "{\"proxied\":true}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(response);
            }
        });
        downstreamStub.start();
    }

    @AfterAll
    static void stopStubServer() {
        if (downstreamStub != null) {
            downstreamStub.stop(0);
        }
    }

    @DynamicPropertySource
    static void overrideGatewayRoutes(DynamicPropertyRegistry registry) {
        String stubUri = "http://localhost:" + stubPort;
        registry.add("spring.cloud.gateway.routes[0].id", () -> "auth-service");
        registry.add("spring.cloud.gateway.routes[0].uri", () -> stubUri);
        registry.add("spring.cloud.gateway.routes[0].predicates[0]", () -> "Path=/api/auth/**, /api/users/**");
        registry.add("spring.cloud.gateway.routes[0].filters[0]", () -> "AuthenticationFilter");

        registry.add("spring.cloud.gateway.routes[1].id", () -> "medicine-service");
        registry.add("spring.cloud.gateway.routes[1].uri", () -> stubUri);
        registry.add("spring.cloud.gateway.routes[1].predicates[0]", () -> "Path=/api/medicines/**");
        registry.add("spring.cloud.gateway.routes[1].filters[0]", () -> "AuthenticationFilter");

        registry.add("spring.cloud.gateway.routes[2].id", () -> "order-service");
        registry.add("spring.cloud.gateway.routes[2].uri", () -> stubUri);
        registry.add("spring.cloud.gateway.routes[2].predicates[0]", () -> "Path=/api/orders/**, /api/payments/**, /api/deliveries/**");
        registry.add("spring.cloud.gateway.routes[2].filters[0]", () -> "AuthenticationFilter");
    }

    private String issueToken(String role, long userId, String email) {
        Key key = Keys.hmacShaKeyFor(Decoders.BASE64.decode(SECRET));
        return Jwts.builder()
                .claim("role", role)
                .claim("userId", userId)
                .claim("email", email)
                .setSubject(email)
                .setIssuedAt(new Date())
                .setExpiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(key, SignatureAlgorithm.HS256)
                .compact();
    }

    @Test
    void gatewayRoutesPublicAuthAndMedicineRequests() {
        webTestClient.post().uri("/api/auth/login")
                .bodyValue("{\"email\":\"u@example.com\",\"password\":\"pw\"}")
                .exchange()
                .expectStatus().isOk()
                .expectBody().jsonPath("$.proxied").isEqualTo(true);
        assertThat(lastPath.get()).isEqualTo("/api/auth/login");

        webTestClient.get().uri("/api/medicines")
                .exchange()
                .expectStatus().isOk();
        assertThat(lastPath.get()).isEqualTo("/api/medicines");
    }

    @Test
    void gatewayPropagatesIdentityHeadersAndEnforcesAdminRolesOverHttp() {
        String userJwt = issueToken("USER", 42L, "user@example.com");
        String adminJwt = issueToken("ADMIN", 1L, "admin@apothecary.com");

        // Protected order route rejects missing token
        webTestClient.get().uri("/api/orders/my")
                .exchange()
                .expectStatus().isUnauthorized();

        // Valid USER token injects identity headers for order & payment routes
        webTestClient.get().uri("/api/orders/my")
                .header("Authorization", "Bearer " + userJwt)
                .header("X-User-Id", "999")
                .header("X-User-Role", "ADMIN")
                .exchange()
                .expectStatus().isOk();
        assertThat(lastUserId.get()).isEqualTo("42");
        assertThat(lastUserRole.get()).isEqualTo("USER");

        webTestClient.post().uri("/api/payments/initiate")
                .header("Authorization", "Bearer " + userJwt)
                .exchange()
                .expectStatus().isOk();
        assertThat(lastPath.get()).isEqualTo("/api/payments/initiate");

        // USER blocked from admin delivery & medicine endpoints
        webTestClient.post().uri("/api/deliveries")
                .header("Authorization", "Bearer " + userJwt)
                .exchange()
                .expectStatus().isForbidden();

        webTestClient.post().uri("/api/medicines")
                .header("Authorization", "Bearer " + userJwt)
                .exchange()
                .expectStatus().isForbidden();

        // ADMIN allowed to create delivery
        webTestClient.post().uri("/api/deliveries")
                .header("Authorization", "Bearer " + adminJwt)
                .exchange()
                .expectStatus().isOk();
        assertThat(lastUserId.get()).isEqualTo("1");
        assertThat(lastUserRole.get()).isEqualTo("ADMIN");

        // Webhook passes without JWT and strips spoofed headers
        webTestClient.post().uri("/api/payments/webhook")
                .header("X-User-Id", "1")
                .header("X-User-Role", "ADMIN")
                .exchange()
                .expectStatus().isOk();
        assertThat(lastUserId.get()).isNull();
        assertThat(lastUserRole.get()).isNull();
    }
}
