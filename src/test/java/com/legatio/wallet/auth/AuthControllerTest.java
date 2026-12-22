package com.legatio.wallet.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.legatio.wallet.business.Business;
import com.legatio.wallet.business.BusinessRepository;
import com.legatio.wallet.common.error.GlobalExceptionHandler;
import com.legatio.wallet.security.AuthenticatedUser;
import com.legatio.wallet.security.JsonAccessDeniedHandler;
import com.legatio.wallet.security.JsonAuthenticationEntryPoint;
import com.legatio.wallet.security.JwtService;
import com.legatio.wallet.security.SecurityConfig;
import com.legatio.wallet.user.User;
import com.legatio.wallet.user.UserRepository;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.sql.SQLException;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AuthController.class)
@Import({
        AuthService.class,
        SecurityConfig.class,
        JwtService.class,
        JsonAuthenticationEntryPoint.class,
        JsonAccessDeniedHandler.class,
        GlobalExceptionHandler.class
})
@TestPropertySource(properties = {
        "app.jwt.secret=test-secret-key-that-is-at-least-32-bytes-long",
        "app.jwt.expiration-seconds=3600",
        "app.jwt.issuer=legatio-team-wallet-test"
})
class AuthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @MockBean
    private BusinessRepository businessRepository;

    @MockBean
    private UserRepository userRepository;

    private Map<String, Business> businesses;
    private Map<String, User> usersByEmail;

    @BeforeEach
    void setUp() {
        reset(businessRepository, userRepository);
        businesses = new ConcurrentHashMap<>();
        usersByEmail = new ConcurrentHashMap<>();

        when(businessRepository.save(any(Business.class))).thenAnswer(invocation -> {
            Business business = invocation.getArgument(0);
            businesses.put(business.getId(), business);
            return business;
        });

        when(userRepository.existsByEmail(anyString())).thenAnswer(invocation ->
                usersByEmail.containsKey(invocation.getArgument(0, String.class)));

        when(userRepository.findByEmail(anyString())).thenAnswer(invocation ->
                Optional.ofNullable(usersByEmail.get(invocation.getArgument(0, String.class))));

        when(userRepository.saveAndFlush(any(User.class))).thenAnswer(invocation -> {
            User user = invocation.getArgument(0);
            usersByEmail.put(user.getEmail(), user);
            return user;
        });
    }

    @Test
    void signupCreatesBusinessAndUserWithBcryptPasswordAndReturnsJwt() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "businessName": "  Acme Demo  ",
                                  "email": "  Alice@Example.com  ",
                                  "password": "password123"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.token").isString())
                .andExpect(jsonPath("$.businessId").isString())
                .andExpect(jsonPath("$.userId").isString())
                .andReturn();

        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        String token = body.get("token").asText();
        String businessId = body.get("businessId").asText();
        String userId = body.get("userId").asText();

        AuthenticatedUser principal = jwtService.parseToken(token);
        assertThat(principal.businessId()).isEqualTo(businessId);
        assertThat(principal.userId()).isEqualTo(userId);
        assertThat(principal.email()).isEqualTo("alice@example.com");

        assertThat(businesses).containsKey(businessId);
        assertThat(businesses.get(businessId).getName()).isEqualTo("Acme Demo");

        User savedUser = usersByEmail.get("alice@example.com");
        assertThat(savedUser).isNotNull();
        assertThat(savedUser.getBusinessId()).isEqualTo(businessId);
        assertThat(savedUser.getPasswordHash()).isNotEqualTo("password123");
        assertThat(savedUser.getPasswordHash()).startsWith("$2");
        assertThat(passwordEncoder.matches("password123", savedUser.getPasswordHash())).isTrue();
    }

    @Test
    void signupRejectsDuplicateEmailCaseInsensitivelyWithEmailTaken() throws Exception {
        mockMvc.perform(post("/api/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "businessName": "First Biz",
                                  "email": "dup@example.com",
                                  "password": "password123"
                                }
                                """))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "businessName": "Second Biz",
                                  "email": "DUP@example.com",
                                  "password": "anotherpassword"
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_TAKEN"))
                .andExpect(jsonPath("$.detail").isString());
    }

    @Test
    void signupMapsConcurrentUniqueConstraintViolationToEmailTaken() throws Exception {
        SQLException sqlException = new SQLException(
                "duplicate key value violates unique constraint \"uk_users_email\"",
                "23505"
        );
        ConstraintViolationException hibernateCve = new ConstraintViolationException(
                "could not execute statement",
                sqlException,
                "uk_users_email"
        );
        when(userRepository.saveAndFlush(any(User.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate email", hibernateCve));

        mockMvc.perform(post("/api/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "businessName": "Racing Biz",
                                  "email": "race@example.com",
                                  "password": "password123"
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_TAKEN"))
                .andExpect(jsonPath("$.detail").isString());
    }

    @Test
    void signupValidatesPasswordLengthEmailAndBusinessName() throws Exception {
        mockMvc.perform(post("/api/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "businessName": "Acme",
                                  "email": "short@example.com",
                                  "password": "short"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION"))
                .andExpect(jsonPath("$.detail").isString());

        mockMvc.perform(post("/api/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "businessName": "Acme",
                                  "email": "long@example.com",
                                  "password": "%s"
                                }
                                """.formatted("a".repeat(73))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION"));

        mockMvc.perform(post("/api/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "businessName": "   ",
                                  "email": "not-an-email",
                                  "password": "password123"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION"));
    }

    @Test
    void loginReturnsJwtForValidCredentials() throws Exception {
        MvcResult signupResult = mockMvc.perform(post("/api/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "businessName": "Login Biz",
                                  "email": "owner@example.com",
                                  "password": "strongpassword"
                                }
                                """))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode signupBody = objectMapper.readTree(signupResult.getResponse().getContentAsString());
        String expectedBusinessId = signupBody.get("businessId").asText();
        String expectedUserId = signupBody.get("userId").asText();

        MvcResult loginResult = mockMvc.perform(post("/api/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "OWNER@example.com",
                                  "password": "strongpassword"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isString())
                .andReturn();

        JsonNode loginBody = objectMapper.readTree(loginResult.getResponse().getContentAsString());
        AuthenticatedUser principal = jwtService.parseToken(loginBody.get("token").asText());
        assertThat(principal.businessId()).isEqualTo(expectedBusinessId);
        assertThat(principal.userId()).isEqualTo(expectedUserId);
        assertThat(principal.email()).isEqualTo("owner@example.com");
    }

    @Test
    void loginReturnsIdenticalInvalidCredentialsForUnknownEmailAndWrongPassword() throws Exception {
        mockMvc.perform(post("/api/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "businessName": "Secure Biz",
                                  "email": "real@example.com",
                                  "password": "correctpassword"
                                }
                                """))
                .andExpect(status().isCreated());

        MvcResult unknownEmailResult = mockMvc.perform(post("/api/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "unknown@example.com",
                                  "password": "correctpassword"
                                }
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
                .andReturn();

        MvcResult wrongPasswordResult = mockMvc.perform(post("/api/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "real@example.com",
                                  "password": "wrongpassword"
                                }
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
                .andReturn();

        assertThat(unknownEmailResult.getResponse().getContentAsString())
                .isEqualTo(wrongPasswordResult.getResponse().getContentAsString());
    }

    @Test
    void loginReturnsInvalidCredentialsForBlankInputs() throws Exception {
        mockMvc.perform(post("/api/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "",
                                  "password": ""
                                }
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
    }
}
