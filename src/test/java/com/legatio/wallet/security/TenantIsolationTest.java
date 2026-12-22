package com.legatio.wallet.security;

import com.legatio.wallet.business.Business;
import com.legatio.wallet.common.error.GlobalExceptionHandler;
import com.legatio.wallet.user.User;
import com.legatio.wallet.user.UserRepository;
import com.legatio.wallet.user.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(TenantIsolationTest.ProbeController.class)
@Import({
        TenantIsolationTest.ProbeController.class,
        SecurityConfig.class,
        JwtService.class,
        CurrentTenant.class,
        UserService.class,
        JsonAuthenticationEntryPoint.class,
        JsonAccessDeniedHandler.class,
        GlobalExceptionHandler.class
})
@TestPropertySource(properties = {
        "app.jwt.secret=test-secret-key-that-is-at-least-32-bytes-long",
        "app.jwt.expiration-seconds=3600",
        "app.jwt.issuer=legatio-team-wallet-test"
})
class TenantIsolationTest {

    @RestController
    @RequestMapping("/api/_test")
    static class ProbeController {

        private final CurrentTenant currentTenant;
        private final UserService userService;

        ProbeController(CurrentTenant currentTenant, UserService userService) {
            this.currentTenant = currentTenant;
            this.userService = userService;
        }

        @GetMapping("/context")
        Map<String, String> context() {
            AuthenticatedUser user = currentTenant.requireUser();
            return Map.of(
                    "businessId", user.businessId(),
                    "userId", user.userId()
            );
        }

        @GetMapping("/users/{id}")
        Map<String, String> user(@PathVariable String id) {
            String businessId = currentTenant.requireBusinessId();
            User found = userService.getByIdForBusiness(id, businessId);
            return Map.of(
                    "id", found.getId(),
                    "businessId", found.getBusinessId()
            );
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @MockBean
    private UserRepository userRepository;

    private User userA;
    private String tokenA;

    @BeforeEach
    void setUp() {
        reset(userRepository);
        Instant now = Instant.parse("2026-12-20T12:00:00.000Z");
        Business bizA = new Business("biz_a", "Business A", now);
        userA = new User("usr_a", bizA, "a@example.com", "$2a$10$dummy", now);
        tokenA = jwtService.generateToken(userA.getId(), bizA.getId(), userA.getEmail());

        when(userRepository.findByIdAndBusinessId("usr_a", "biz_a"))
                .thenReturn(Optional.of(userA));
        when(userRepository.findByIdAndBusinessId("usr_b", "biz_a"))
                .thenReturn(Optional.empty());
        when(userRepository.findByIdAndBusinessId("usr_missing", "biz_a"))
                .thenReturn(Optional.empty());
    }

    @Test
    void protectedEndpointsReturn401UnauthenticatedWhenTokenMissingOrInvalid() throws Exception {
        mockMvc.perform(get("/api/_test/context"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        mockMvc.perform(get("/api/_test/context").header("Authorization", "Basic abc123"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        mockMvc.perform(get("/api/_test/context").header("Authorization", "Bearer   "))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        mockMvc.perform(get("/api/_test/context").header("Authorization", "Bearer tampered.jwt.token"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void extractsBusinessIdAndUserIdStrictlyFromJwtIgnoringClientSuppliedValues() throws Exception {
        mockMvc.perform(get("/api/_test/context")
                        .param("businessId", "biz_b")
                        .header("X-Business-Id", "biz_b")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.businessId").value("biz_a"))
                .andExpect(jsonPath("$.userId").value("usr_a"));
    }

    @Test
    void allowsAccessToOwnBusinessResource() throws Exception {
        mockMvc.perform(get("/api/_test/users/usr_a")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("usr_a"))
                .andExpect(jsonPath("$.businessId").value("biz_a"));
    }

    @Test
    void returns404NotFoundForAnotherBusinessResourceIdenticalToMissingResource() throws Exception {
        MvcResult crossTenantResult = mockMvc.perform(get("/api/_test/users/usr_b")
                        .param("businessId", "biz_b")
                        .header("X-Business-Id", "biz_b")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andReturn();

        MvcResult missingResult = mockMvc.perform(get("/api/_test/users/usr_missing")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andReturn();

        assertThat(crossTenantResult.getResponse().getContentAsString())
                .isEqualTo(missingResult.getResponse().getContentAsString());
    }
}
