package com.apothecary.gateway.filter;

import com.apothecary.gateway.util.JwtUtil;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.test.util.ReflectionTestUtils;
import reactor.core.publisher.Mono;

import java.security.Key;
import java.util.Date;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class AuthenticationFilterTest {

    private static final String SECRET = "404E635266556A586E3272357538782F413F4428472B4B6250645367566B5970";

    private GatewayFilter filter;
    private JwtUtil jwtUtil;

    @BeforeEach
    void setUp() {
        jwtUtil = new JwtUtil();
        ReflectionTestUtils.setField(jwtUtil, "secretKey", SECRET);

        AuthenticationFilter authenticationFilter = new AuthenticationFilter();
        ReflectionTestUtils.setField(authenticationFilter, "jwtUtil", jwtUtil);
        filter = authenticationFilter.apply(new AuthenticationFilter.Config());
    }

    private String token(String role, long userId, String email) {
        return Jwts.builder()
                .claim("role", role)
                .claim("userId", userId)
                .claim("email", email)
                .setSubject(email)
                .setIssuedAt(new Date())
                .setExpiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(signKey(), SignatureAlgorithm.HS256)
                .compact();
    }

    private Key signKey() {
        return Keys.hmacShaKeyFor(Decoders.BASE64.decode(SECRET));
    }

    private MockServerWebExchange exchange(HttpMethod method, String path, String authorization) {
        MockServerHttpRequest.BaseBuilder<?> builder = MockServerHttpRequest.method(method, "http://localhost" + path);
        if (authorization != null) {
            builder.header("Authorization", authorization);
        }
        return MockServerWebExchange.from(builder.build());
    }

    private GatewayFilterChain chain(AtomicReference<ServerWebExchange> captured) {
        return exchange -> {
            captured.set(exchange);
            return Mono.empty();
        };
    }

    @Test
    void publicCatalogEndpointPassesWithoutToken() {
        AtomicReference<ServerWebExchange> captured = new AtomicReference<>();
        MockServerWebExchange exchange = exchange(HttpMethod.GET, "/api/medicines", null);

        filter.filter(exchange, chain(captured)).block();

        assertNotNull(captured.get());
        assertNull(exchange.getResponse().getStatusCode());
    }

    @Test
    void missingAuthorizationHeaderRejected() {
        AtomicReference<ServerWebExchange> captured = new AtomicReference<>();
        MockServerWebExchange exchange = exchange(HttpMethod.GET, "/api/orders/my", null);

        filter.filter(exchange, chain(captured)).block();

        assertNull(captured.get());
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }

    @Test
    void malformedAuthorizationHeaderRejected() {
        AtomicReference<ServerWebExchange> captured = new AtomicReference<>();
        MockServerWebExchange exchange = exchange(HttpMethod.GET, "/api/orders/my", "Token abc");

        filter.filter(exchange, chain(captured)).block();

        assertNull(captured.get());
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }

    @Test
    void tamperedTokenRejected() {
        AtomicReference<ServerWebExchange> captured = new AtomicReference<>();
        MockServerWebExchange exchange = exchange(HttpMethod.GET, "/api/orders/my", "Bearer " + token("USER", 7L, "user@example.com") + "x");

        filter.filter(exchange, chain(captured)).block();

        assertNull(captured.get());
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }

    @Test
    void userBlockedFromAdminOnlyEndpoint() {
        AtomicReference<ServerWebExchange> captured = new AtomicReference<>();
        MockServerWebExchange exchange = exchange(HttpMethod.POST, "/api/medicines",
                "Bearer " + token("USER", 7L, "user@example.com"));

        filter.filter(exchange, chain(captured)).block();

        assertNull(captured.get());
        assertEquals(HttpStatus.FORBIDDEN, exchange.getResponse().getStatusCode());
    }

    @Test
    void userPatchOnOrdersBlocked() {
        AtomicReference<ServerWebExchange> captured = new AtomicReference<>();
        MockServerWebExchange exchange = exchange(HttpMethod.PATCH, "/api/orders/1/status",
                "Bearer " + token("USER", 7L, "user@example.com"));

        filter.filter(exchange, chain(captured)).block();

        assertNull(captured.get());
        assertEquals(HttpStatus.FORBIDDEN, exchange.getResponse().getStatusCode());
    }

    @Test
    void validUserTokenInjectsIdentityHeaders() {
        String validToken = token("USER", 7L, "user@example.com");
        assertEquals("USER", jwtUtil.getClaims(validToken).get("role", String.class));

        AtomicReference<ServerWebExchange> captured = new AtomicReference<>();
        MockServerWebExchange exchange = exchange(HttpMethod.GET, "/api/orders/my",
                "Bearer " + validToken);

        filter.filter(exchange, chain(captured)).block();

        assertNotNull(captured.get());
        assertEquals("7", captured.get().getRequest().getHeaders().getFirst("X-User-Id"));
        assertEquals("USER", captured.get().getRequest().getHeaders().getFirst("X-User-Role"));
        assertEquals("user@example.com", captured.get().getRequest().getHeaders().getFirst("X-User-Email"));
    }

    @Test
    void adminCanReachAdminOnlyEndpoint() {
        AtomicReference<ServerWebExchange> captured = new AtomicReference<>();
        MockServerWebExchange exchange = exchange(HttpMethod.POST, "/api/medicines",
                "Bearer " + token("ADMIN", 1L, "admin@apothecary.com"));

        filter.filter(exchange, chain(captured)).block();

        assertNotNull(captured.get());
        assertEquals("ADMIN", captured.get().getRequest().getHeaders().getFirst("X-User-Role"));
        assertNull(exchange.getResponse().getStatusCode());
    }

    @Test
    void clientSuppliedIdentityHeadersAreOverwritten() {
        AtomicReference<ServerWebExchange> captured = new AtomicReference<>();
        MockServerHttpRequest request = MockServerHttpRequest
                .method(HttpMethod.GET, "http://localhost/api/orders/my")
                .header("Authorization", "Bearer " + token("USER", 7L, "user@example.com"))
                .header("X-User-Id", "1")
                .header("X-User-Role", "ADMIN")
                .build();
        MockServerWebExchange exchange = MockServerWebExchange.from(request);

        filter.filter(exchange, chain(captured)).block();

        assertNotNull(captured.get());
        assertEquals("7", captured.get().getRequest().getHeaders().getFirst("X-User-Id"));
        assertEquals("USER", captured.get().getRequest().getHeaders().getFirst("X-User-Role"));
    }

    @Test
    void webhookEndpointPassesWithoutTokenAndStripsIdentityHeaders() {
        AtomicReference<ServerWebExchange> captured = new AtomicReference<>();
        MockServerHttpRequest request = MockServerHttpRequest
                .method(HttpMethod.POST, "http://localhost/api/payments/webhook")
                .header("X-User-Id", "1")
                .header("X-User-Role", "ADMIN")
                .build();
        MockServerWebExchange exchange = MockServerWebExchange.from(request);

        filter.filter(exchange, chain(captured)).block();

        assertNotNull(captured.get());
        assertNull(exchange.getResponse().getStatusCode());
        assertNull(captured.get().getRequest().getHeaders().getFirst("X-User-Id"));
        assertNull(captured.get().getRequest().getHeaders().getFirst("X-User-Role"));
    }

    @Test
    void userBlockedFromDeliveryAdminEndpoints() {
        AtomicReference<ServerWebExchange> captured = new AtomicReference<>();
        MockServerWebExchange createExchange = exchange(HttpMethod.POST, "/api/deliveries",
                "Bearer " + token("USER", 7L, "user@example.com"));
        filter.filter(createExchange, chain(captured)).block();
        assertNull(captured.get());
        assertEquals(HttpStatus.FORBIDDEN, createExchange.getResponse().getStatusCode());

        MockServerWebExchange updateExchange = exchange(HttpMethod.PATCH, "/api/deliveries/order/10/status",
                "Bearer " + token("USER", 7L, "user@example.com"));
        filter.filter(updateExchange, chain(captured)).block();
        assertNull(captured.get());
        assertEquals(HttpStatus.FORBIDDEN, updateExchange.getResponse().getStatusCode());
    }

    @Test
    void tokenMissingIdentityClaimsRejected() {
        String incompleteToken = Jwts.builder()
                .setSubject("user@example.com")
                .setIssuedAt(new Date())
                .setExpiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(signKey(), SignatureAlgorithm.HS256)
                .compact();

        AtomicReference<ServerWebExchange> captured = new AtomicReference<>();
        MockServerWebExchange exchange = exchange(HttpMethod.GET, "/api/orders/my", "Bearer " + incompleteToken);

        filter.filter(exchange, chain(captured)).block();

        assertNull(captured.get());
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }

    @Test
    void expiredTokenRejected() {
        String expired = Jwts.builder()
                .claim("role", "USER")
                .claim("userId", 7L)
                .setSubject("user@example.com")
                .setIssuedAt(new Date(System.currentTimeMillis() - 120_000))
                .setExpiration(new Date(System.currentTimeMillis() - 60_000))
                .signWith(signKey(), SignatureAlgorithm.HS256)
                .compact();

        AtomicReference<ServerWebExchange> captured = new AtomicReference<>();
        MockServerWebExchange exchange = exchange(HttpMethod.GET, "/api/orders/my", "Bearer " + expired);

        filter.filter(exchange, chain(captured)).block();

        assertNull(captured.get());
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }
}
