package com.apothecary.gateway.filter;

import com.apothecary.gateway.util.JwtUtil;
import io.jsonwebtoken.Claims;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.cloud.gateway.filter.factory.AbstractGatewayFilterFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;

@Component
@Slf4j
public class AuthenticationFilter extends AbstractGatewayFilterFactory<AuthenticationFilter.Config> {

    @Autowired
    private JwtUtil jwtUtil;

    public AuthenticationFilter() {
        super(Config.class);
    }

    @Override
    public GatewayFilter apply(Config config) {
        return ((exchange, chain) -> {
            
            String path = exchange.getRequest().getURI().getPath();
            
            // Public endpoints that don't require authentication
            if (isPublicEndpoint(path, exchange.getRequest().getMethod().name())) {
                ServerHttpRequest strippedRequest = exchange.getRequest().mutate()
                        .headers(headers -> {
                            headers.remove("X-User-Id");
                            headers.remove("X-User-Role");
                            headers.remove("X-User-Email");
                        })
                        .build();
                return chain.filter(exchange.mutate().request(strippedRequest).build());
            }

            if (!exchange.getRequest().getHeaders().containsKey(HttpHeaders.AUTHORIZATION)) {
                return onError(exchange, "Missing authorization header", HttpStatus.UNAUTHORIZED);
            }

            String authHeader = exchange.getRequest().getHeaders().get(HttpHeaders.AUTHORIZATION).get(0);
            if (authHeader != null && authHeader.startsWith("Bearer ")) {
                authHeader = authHeader.substring(7);
            } else {
                return onError(exchange, "Authorization header must use the Bearer scheme, e.g. 'Bearer <token>'", HttpStatus.UNAUTHORIZED);
            }

            try {
                jwtUtil.validateToken(authHeader);
                Claims claims = jwtUtil.getClaims(authHeader);
                
                // Extract role and userId from claims and add them as headers for downstream services
                String role = claims.get("role", String.class);
                Number userIdClaim = claims.get("userId", Number.class);
                if (role == null || role.isBlank() || userIdClaim == null) {
                    return onError(exchange, "Token missing required identity claims", HttpStatus.UNAUTHORIZED);
                }
                Long userId = userIdClaim.longValue();

                // Admin specific endpoints protection
                if (isAdminOnlyEndpoint(path, exchange.getRequest().getMethod().name()) && !"ADMIN".equals(role)) {
                    return onError(exchange, "Admin access required", HttpStatus.FORBIDDEN);
                }

                ServerHttpRequest request = exchange.getRequest().mutate()
                        .header("X-User-Id", String.valueOf(userId))
                        .header("X-User-Role", role)
                        .header("X-User-Email", claims.getSubject())
                        .build();
                
                return chain.filter(exchange.mutate().request(request).build());

            } catch (Exception e) {
                log.warn("JWT validation failed for path {}: {}", path, e.getMessage());
                return onError(exchange, "Unauthorized access to application", HttpStatus.UNAUTHORIZED);
            }
        });
    }
    
    private boolean isPublicEndpoint(String path, String method) {
        if ("OPTIONS".equalsIgnoreCase(method)) return true;
        if (path.startsWith("/api/auth/")) return true;
        if ("/api/payments/webhook".equals(path) && "POST".equalsIgnoreCase(method)) return true;
        if (path.startsWith("/v3/api-docs") || path.startsWith("/swagger-ui")) return true;
        // Medicines GET APIs are public
        if (path.startsWith("/api/medicines") && "GET".equalsIgnoreCase(method)) return true;
        return false;
    }
    
    private boolean isAdminOnlyEndpoint(String path, String method) {
        if (path.startsWith("/api/medicines") && ("POST".equalsIgnoreCase(method) || "PUT".equalsIgnoreCase(method) || "PATCH".equalsIgnoreCase(method))) {
            return true;
        }
        if (path.startsWith("/api/orders") && "PATCH".equalsIgnoreCase(method)) {
            return true;
        }
        if (("/api/orders".equals(path) || "/api/orders/".equals(path)) && "GET".equalsIgnoreCase(method)) {
            return true;
        }
        if (path.startsWith("/api/deliveries") && ("POST".equalsIgnoreCase(method) || "PATCH".equalsIgnoreCase(method))) {
            return true;
        }
        if (("/api/deliveries".equals(path) || "/api/deliveries/".equals(path)) && "GET".equalsIgnoreCase(method)) {
            return true;
        }
        return false;
    }

    private Mono<Void> onError(ServerWebExchange exchange, String err, HttpStatus httpStatus) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(httpStatus);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        String body = "{\"status\":" + httpStatus.value()
                + ",\"error\":\"" + httpStatus.getReasonPhrase()
                + "\",\"message\":\"" + err + "\"}";
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        return response.writeWith(Mono.just(response.bufferFactory().wrap(bytes)));
    }

    public static class Config {
    }
}
