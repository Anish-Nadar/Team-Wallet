package com.legatio.wallet.security;

import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final String SECRET = "unit-test-secret-key-with-at-least-32-bytes";
    private static final String OTHER_SECRET = "another-secret-key-with-at-least-32-bytes!!";
    private static final String ISSUER = "legatio-team-wallet-test";
    private static final Instant BASE_TIME = Instant.parse("2026-12-20T12:00:00.000Z");

    private final Clock fixedClock = Clock.fixed(BASE_TIME, ZoneOffset.UTC);

    @Test
    void generatesAndParsesValidTokenWithIdentityClaims() {
        JwtService jwtService = new JwtService(new JwtProperties(SECRET, 3600, ISSUER), fixedClock);

        String token = jwtService.generateToken("usr_1", "biz_1", "alice@example.com");
        AuthenticatedUser user = jwtService.parseToken(token);

        assertThat(user.userId()).isEqualTo("usr_1");
        assertThat(user.businessId()).isEqualTo("biz_1");
        assertThat(user.email()).isEqualTo("alice@example.com");
    }

    @Test
    void rejectsExpiredToken() {
        JwtService issuerService = new JwtService(new JwtProperties(SECRET, 60, ISSUER), fixedClock);
        JwtService laterService = new JwtService(
                new JwtProperties(SECRET, 60, ISSUER),
                Clock.fixed(BASE_TIME.plusSeconds(61), ZoneOffset.UTC)
        );

        String token = issuerService.generateToken("usr_1", "biz_1", "alice@example.com");

        assertThatThrownBy(() -> laterService.parseToken(token))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void rejectsTokenSignedWithDifferentSecret() {
        JwtService signer = new JwtService(new JwtProperties(SECRET, 3600, ISSUER), fixedClock);
        JwtService verifier = new JwtService(new JwtProperties(OTHER_SECRET, 3600, ISSUER), fixedClock);

        String token = signer.generateToken("usr_1", "biz_1", "alice@example.com");

        assertThatThrownBy(() -> verifier.parseToken(token))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void rejectsTokenWithWrongIssuer() {
        JwtService signer = new JwtService(new JwtProperties(SECRET, 3600, "other-issuer"), fixedClock);
        JwtService verifier = new JwtService(new JwtProperties(SECRET, 3600, ISSUER), fixedClock);

        String token = signer.generateToken("usr_1", "biz_1", "alice@example.com");

        assertThatThrownBy(() -> verifier.parseToken(token))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void rejectsTokenMissingBusinessIdClaim() {
        SecretKey key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
        String token = Jwts.builder()
                .issuer(ISSUER)
                .subject("usr_1")
                .claim("userId", "usr_1")
                .claim("email", "alice@example.com")
                .issuedAt(Date.from(BASE_TIME))
                .expiration(Date.from(BASE_TIME.plusSeconds(3600)))
                .signWith(key, Jwts.SIG.HS256)
                .compact();

        JwtService jwtService = new JwtService(new JwtProperties(SECRET, 3600, ISSUER), fixedClock);

        assertThatThrownBy(() -> jwtService.parseToken(token))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void rejectsShortOrBlankSecret() {
        assertThatThrownBy(() -> new JwtService(new JwtProperties("too-short", 3600, ISSUER), fixedClock))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new JwtService(new JwtProperties("   ", 3600, ISSUER), fixedClock))
                .isInstanceOf(IllegalStateException.class);
    }
}
