package com.apothecary.auth.security;

import com.apothecary.auth.entity.Role;
import com.apothecary.auth.entity.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Date;

import static org.junit.jupiter.api.Assertions.*;

class JwtUtilTest {

    private static final String SECRET = "404E635266556A586E3272357538782F413F4428472B4B6250645367566B5970";

    private JwtUtil jwtUtil;
    private User user;

    @BeforeEach
    void setUp() {
        jwtUtil = new JwtUtil();
        ReflectionTestUtils.setField(jwtUtil, "secretKey", SECRET);
        ReflectionTestUtils.setField(jwtUtil, "jwtExpiration", 86_400_000L);

        user = User.builder()
                .id(42L)
                .name("Test User")
                .email("test@example.com")
                .password("hashed")
                .role(Role.ADMIN)
                .build();
    }

    @Test
    void generatedTokenCarriesIdentityClaims() {
        String token = jwtUtil.generateToken(user);
        Claims claims = jwtUtil.extractClaim(token, c -> c);

        assertEquals("test@example.com", claims.getSubject());
        assertEquals("test@example.com", claims.get("email", String.class));
        assertEquals("ADMIN", claims.get("role", String.class));
        assertEquals(42, claims.get("userId", Integer.class));
        assertTrue(claims.getExpiration().after(new Date()));
    }

    @Test
    void tokenIsValidForMatchingUser() {
        String token = jwtUtil.generateToken(user);
        UserDetails details = org.springframework.security.core.userdetails.User
                .withUsername("test@example.com").password("hashed").authorities("ROLE_ADMIN").build();

        assertTrue(jwtUtil.isTokenValid(token, details));
    }

    @Test
    void tokenIsInvalidForDifferentUser() {
        String token = jwtUtil.generateToken(user);
        UserDetails details = org.springframework.security.core.userdetails.User
                .withUsername("other@example.com").password("hashed").authorities("ROLE_USER").build();

        assertFalse(jwtUtil.isTokenValid(token, details));
    }

    @Test
    void expiredTokenIsRejected() {
        ReflectionTestUtils.setField(jwtUtil, "jwtExpiration", -1_000L);
        String token = jwtUtil.generateToken(user);
        UserDetails details = org.springframework.security.core.userdetails.User
                .withUsername("test@example.com").password("hashed").authorities("ROLE_ADMIN").build();

        assertFalse(jwtUtil.isTokenValid(token, details));
    }

    @Test
    void tamperedTokenThrows() {
        String token = jwtUtil.generateToken(user) + "tampered";

        assertThrows(JwtException.class, () -> jwtUtil.extractUsername(token));
    }

    @Test
    void tokenSignedWithDifferentSecretThrows() {
        JwtUtil other = new JwtUtil();
        ReflectionTestUtils.setField(other, "secretKey",
                "5367566B5970337336763979244226452948404D635166546A576E5A7234753778");
        ReflectionTestUtils.setField(other, "jwtExpiration", 86_400_000L);
        String foreignToken = other.generateToken(user);

        assertThrows(JwtException.class, () -> jwtUtil.extractUsername(foreignToken));
    }
}
