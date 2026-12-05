package ru.mirea.autopartsstore.auth.service;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import ru.mirea.autopartsstore.auth.entity.AppUser;
import ru.mirea.autopartsstore.auth.entity.UserRole;

import java.util.Date;

import static org.junit.jupiter.api.Assertions.*;

class JwtServiceTest {
    private static final String SECRET = "MDEyMzQ1Njc4OTAxMjM0NTY3ODkwMTIzNDU2Nzg5MDE=";
    private final JwtService jwt = new JwtService(SECRET, 60_000);

    @Test
    void emailChangeDoesNotTransferTokenToAnotherUser() {
        AppUser original = user(1L, "old@example.test");
        String token = jwt.generateToken(original);
        original.setEmail("new@example.test");
        AppUser replacement = user(2L, "old@example.test");

        assertEquals(1L, jwt.extractUserId(token));
        assertTrue(jwt.isTokenValid(token, original));
        assertFalse(jwt.isTokenValid(token, replacement));
    }

    @Test
    void rejectsLegacyEmailSubjectEvenWhenUserIdClaimExists() {
        String legacy = Jwts.builder().subject("old@example.test")
                .claim("userId", 1L).expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(SECRET))).compact();
        assertThrows(IllegalArgumentException.class, () -> jwt.extractUserId(legacy));
        assertFalse(jwt.isTokenValid(legacy, user(1L, "old@example.test")));
    }

    @Test
    void expiredTokenIsRejected() {
        String expired = new JwtService(SECRET, -60_000).generateToken(user(1L, "a@example.test"));
        assertThrows(io.jsonwebtoken.ExpiredJwtException.class, () -> jwt.extractUserId(expired));
    }

    private static AppUser user(long id, String email) {
        AppUser user = new AppUser();
        user.setId(id);
        user.setEmail(email);
        user.setRole(UserRole.USER);
        return user;
    }
}
