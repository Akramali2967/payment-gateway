package com.paymentgateway.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.util.Date;
import java.util.UUID;

/**
 * Issues and validates the short-lived JWT *access* token. Refresh tokens are NOT JWTs —
 * they are opaque random strings persisted in RefreshToken, which is what allows server-side
 * revocation. The access token is intentionally short-lived (15 min) so a leaked token has a
 * small blast radius; the refresh token is what carries the long-lived session.
 */
@Component
public class JwtService {

    private final SecretKey signingKey;
    private final long accessTokenExpiryMs;

    public JwtService(
            @Value("${jwt.secret}") String secret,
            @Value("${jwt.access-token-expiry-ms}") long accessTokenExpiryMs) {
        this.signingKey = Keys.hmacShaKeyFor(secret.getBytes());
        this.accessTokenExpiryMs = accessTokenExpiryMs;
    }

    public String generateAccessToken(UUID merchantId, String email, String role) {
        Date now = new Date();
        return Jwts.builder()
                .subject(merchantId.toString())
                .claim("email", email)
                .claim("role", role)
                .issuedAt(now)
                .expiration(new Date(now.getTime() + accessTokenExpiryMs))
                .signWith(signingKey)
                .compact();
    }

    public Claims parseClaims(String token) {
        // Throws JwtException (expired/malformed/bad signature) which the filter catches
        // and turns into an unauthenticated request rather than a 500.
        return Jwts.parser().verifyWith(signingKey).build()
                .parseSignedClaims(token)
                .getPayload();
    }

    public UUID extractMerchantId(String token) {
        return UUID.fromString(parseClaims(token).getSubject());
    }

    public String extractRole(String token) {
        return parseClaims(token).get("role", String.class);
    }
}
