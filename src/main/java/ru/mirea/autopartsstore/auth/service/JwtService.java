package ru.mirea.autopartsstore.auth.service;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import ru.mirea.autopartsstore.auth.entity.AppUser;

import javax.crypto.SecretKey;
import java.util.Date;

@Service
public class JwtService {

    private final SecretKey key;
    private final long expiration;

    public JwtService(
            @Value("${jwt.secret}") String secret,
            @Value("${jwt.expiration}") long expiration
    ) {
        this.key = Keys.hmacShaKeyFor(
                Decoders.BASE64.decode(secret)
        );

        this.expiration = expiration;
    }

    public String generateToken(AppUser user) {

        Date now = new Date();

        Date expirationDate =
                new Date(now.getTime() + expiration);

        return Jwts.builder()
                .subject(user.getId().toString())
                .claim(
                        "role",
                        user.getRole().name()
                )
                .claim(
                        "userId",
                        user.getId()
                )
                .issuedAt(now)
                .expiration(expirationDate)
                .signWith(key)
                .compact();
    }

    public Long extractUserId(String token) {
        String subject = extractClaims(token).getSubject();
        // Reject legacy email subjects instead of binding them to a new account.
        if (subject == null || !subject.matches("[1-9][0-9]*")) {
            throw new IllegalArgumentException("Invalid token subject");
        }
        return Long.valueOf(subject);
    }

    public boolean isTokenValid(
            String token,
            AppUser user
    ) {

        Claims claims = extractClaims(token);

        return user.getId() != null
                && user.getId().toString().equals(claims.getSubject())
                && claims.getExpiration() != null
                && claims.getExpiration()
                .after(new Date());
    }

    private Claims extractClaims(String token) {

        return Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }
}
