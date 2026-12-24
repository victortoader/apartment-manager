package com.apartmentmanager.security;

import com.apartmentmanager.model.Role;
import com.apartmentmanager.util.RequiredEnv;
import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import io.jsonwebtoken.security.WeakKeyException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.util.Base64;
import java.util.Date;

@Component
public class JwtUtil {

    private final SecretKey key;
    private final long expirationMs;

    /**
     * The signing key comes from JWT_SECRET (env var, or the root .env file in local dev); startup
     * fails without it. {@code app.jwt.secret} overrides it, which only the tests set.
     */
    public JwtUtil(@Value("${app.jwt.secret:}") String secret,
                   @Value("${app.jwt.expiration-ms}") long expirationMs) {
        this.key = signingKey(secret.isBlank() ? RequiredEnv.require("JWT_SECRET") : secret);
        this.expirationMs = expirationMs;
    }

    private static SecretKey signingKey(String base64Secret) {
        try {
            return Keys.hmacShaKeyFor(Base64.getDecoder().decode(base64Secret.trim()));
        } catch (IllegalArgumentException | WeakKeyException e) {
            throw new IllegalStateException("JWT_SECRET must be a Base64-encoded key of at least 32 bytes "
                    + "(generate one with: openssl rand -base64 32)", e);
        }
    }

    public String generateToken(String username, Role role) {
        return Jwts.builder()
                .subject(username)
                .claim("role", role.name())
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + expirationMs))
                .signWith(key)
                .compact();
    }

    public String getUsernameFromToken(String token) {
        return getClaims(token).getPayload().getSubject();
    }

    public Role getRoleFromToken(String token) {
        String role = getClaims(token).getPayload().get("role", String.class);
        return Role.valueOf(role);
    }

    public boolean validateToken(String token) {
        try {
            getClaims(token);
            return true;
        } catch (JwtException | IllegalArgumentException e) {
            return false;
        }
    }

    private Jws<Claims> getClaims(String token) {
        return Jwts.parser().verifyWith(key).build().parseSignedClaims(token);
    }
}
