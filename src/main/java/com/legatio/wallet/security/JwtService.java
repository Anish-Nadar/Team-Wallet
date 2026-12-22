package com.legatio.wallet.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;

@Service
public class JwtService {

    static final String CLAIM_USER_ID = "userId";
    static final String CLAIM_BUSINESS_ID = "businessId";
    static final String CLAIM_EMAIL = "email";

    private static final int MIN_SECRET_BYTES = 32;

    private final SecretKey signingKey;
    private final long expirationSeconds;
    private final String issuer;
    private final Clock clock;

    public JwtService(JwtProperties properties, Clock clock) {
        if (properties.secret() == null || properties.secret().isBlank()) {
            throw new IllegalStateException("JWT_SECRET must be configured");
        }
        byte[] secretBytes = properties.secret().getBytes(StandardCharsets.UTF_8);
        if (secretBytes.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("JWT_SECRET must be at least 32 UTF-8 bytes");
        }
        if (properties.expirationSeconds() <= 0) {
            throw new IllegalStateException("app.jwt.expiration-seconds must be positive");
        }
        if (properties.issuer() == null || properties.issuer().isBlank()) {
            throw new IllegalStateException("app.jwt.issuer must not be blank");
        }

        this.signingKey = Keys.hmacShaKeyFor(secretBytes);
        this.expirationSeconds = properties.expirationSeconds();
        this.issuer = properties.issuer();
        this.clock = clock;
    }

    public String generateToken(String userId, String businessId, String email) {
        Instant now = clock.instant();
        Instant expiresAt = now.plusSeconds(expirationSeconds);

        return Jwts.builder()
                .issuer(issuer)
                .subject(userId)
                .claim(CLAIM_USER_ID, userId)
                .claim(CLAIM_BUSINESS_ID, businessId)
                .claim(CLAIM_EMAIL, email)
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiresAt))
                .signWith(signingKey, Jwts.SIG.HS256)
                .compact();
    }

    public AuthenticatedUser parseToken(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(signingKey)
                .requireIssuer(issuer)
                .clock(() -> Date.from(clock.instant()))
                .build()
                .parseSignedClaims(token)
                .getPayload();

        String subject = claims.getSubject();
        String userId = claims.get(CLAIM_USER_ID, String.class);
        String businessId = claims.get(CLAIM_BUSINESS_ID, String.class);
        String email = claims.get(CLAIM_EMAIL, String.class);

        if (isBlank(subject) || isBlank(userId) || isBlank(businessId) || isBlank(email)) {
            throw new JwtException("Missing required identity claims");
        }
        if (!subject.equals(userId)) {
            throw new JwtException("Token subject does not match userId claim");
        }

        return new AuthenticatedUser(userId, businessId, email);
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
