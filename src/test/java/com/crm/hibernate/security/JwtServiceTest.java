package com.crm.hibernate.security;

import org.junit.jupiter.api.Test;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JwtServiceTest {

    private static final String SECRET = "MDEyMzQ1Njc4OTAxMjM0NTY3ODkwMTIzNDU2Nzg5MDE=";

    @Test
    void generatedTokenContainsUsernameAndIsValid() {
        JwtService jwtService = new JwtService(SECRET, Duration.ofHours(1));
        UserDetailsFixture user = new UserDetailsFixture();

        String token = jwtService.generateToken(user);

        assertEquals("bob.taylor", jwtService.extractUsername(token));
        assertTrue(jwtService.isValid(token, user));
        assertEquals(3600, jwtService.getExpirationSeconds());
    }

    @Test
    void revokedTokenIsNoLongerValid() {
        JwtService jwtService = new JwtService(SECRET, Duration.ofHours(1));
        UserDetailsFixture user = new UserDetailsFixture();
        String token = jwtService.generateToken(user);

        jwtService.revoke(token);

        assertFalse(jwtService.isValid(token, user));
    }

    @Test
    void usernameIsNormalizedToLowercase() {
        JwtService jwtService = new JwtService(SECRET, Duration.ofHours(1));
        UserDetailsFixture user = new UserDetailsFixture();

        String token = jwtService.generateToken(user);

        assertEquals("bob.taylor", jwtService.extractUsername(token));
    }

    @Test
    void wrongUserMakesTokenInvalid() {
        JwtService jwtService = new JwtService(SECRET, Duration.ofHours(1));
        String token = jwtService.generateToken(new UserDetailsFixture());
        UserDetails another =
                org.springframework.security.core.userdetails.User
                        .withUsername("another.user").password("secret").roles("TRAINEE").build();

        assertFalse(jwtService.isValid(token, another));
    }

    @Test
    void revokeRejectsTokenWithoutIdentifier() {
        JwtService jwtService = new JwtService(SECRET, Duration.ofHours(1));
        String tokenWithoutId = Jwts.builder()
                .subject("bob.taylor")
                .issuedAt(new java.util.Date())
                .expiration(new java.util.Date(System.currentTimeMillis() + 60_000))
                .signWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(SECRET)))
                .compact();

        assertThrows(IllegalArgumentException.class,
                () -> jwtService.revoke(tokenWithoutId));
    }

    private static final class UserDetailsFixture extends User {
        private UserDetailsFixture() {
            super("bob.taylor", "secret", java.util.List.of(
                    new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_TRAINEE")));
        }
    }
}
