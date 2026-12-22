package com.legatio.wallet.security;

import com.legatio.wallet.health.HealthController;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(HealthController.class)
@Import({
        SecurityConfig.class,
        JwtService.class,
        JsonAuthenticationEntryPoint.class,
        JsonAccessDeniedHandler.class
})
@TestPropertySource(properties = {
        "app.jwt.secret=test-secret-key-that-is-at-least-32-bytes-long",
        "app.jwt.expiration-seconds=3600",
        "app.jwt.issuer=legatio-team-wallet-test",
        "app.cors.allowed-origins=https://wallet.example.com, http://localhost:5173"
})
class CorsSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void preflightFromAllowedOriginSucceedsWithExpectedHeaders() throws Exception {
        mockMvc.perform(options("/api/topups")
                        .header("Origin", "https://wallet.example.com")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "Authorization,Content-Type,Idempotency-Key,X-Clock"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://wallet.example.com"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Credentials"));
    }

    @Test
    void preflightFromUnlistedOriginIsRejected() throws Exception {
        mockMvc.perform(options("/api/topups")
                        .header("Origin", "https://evil.example.com")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void protectedEndpointFromAllowedOriginStillRequiresJwt() throws Exception {
        mockMvc.perform(get("/api/wallet")
                        .header("Origin", "https://wallet.example.com"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://wallet.example.com"))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void corsPropertiesRejectsWildcardsAndHandlesBlankDefault() {
        CorsProperties blank = new CorsProperties();
        assertThat(blank.parsedAllowedOrigins()).isEmpty();

        CorsProperties valid = new CorsProperties();
        valid.setAllowedOrigins(" https://a.example.com , https://b.example.com ");
        assertThat(valid.parsedAllowedOrigins())
                .containsExactly("https://a.example.com", "https://b.example.com");

        CorsProperties wildcard = new CorsProperties();
        wildcard.setAllowedOrigins("*");
        assertThatThrownBy(wildcard::parsedAllowedOrigins)
                .isInstanceOf(IllegalArgumentException.class);
    }
}
