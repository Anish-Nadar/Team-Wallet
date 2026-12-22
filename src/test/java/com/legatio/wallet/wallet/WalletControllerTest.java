package com.legatio.wallet.wallet;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.legatio.wallet.business.Business;
import com.legatio.wallet.business.BusinessRepository;
import com.legatio.wallet.common.error.GlobalExceptionHandler;
import com.legatio.wallet.idempotency.IdempotencyRecord;
import com.legatio.wallet.idempotency.IdempotencyRecordRepository;
import com.legatio.wallet.idempotency.IdempotencyService;
import com.legatio.wallet.idempotency.RequestFingerprintService;
import com.legatio.wallet.security.CurrentTenant;
import com.legatio.wallet.security.JsonAccessDeniedHandler;
import com.legatio.wallet.security.JsonAuthenticationEntryPoint;
import com.legatio.wallet.security.JwtService;
import com.legatio.wallet.security.SecurityConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(WalletController.class)
@Import({
        WalletService.class,
        LedgerTimeService.class,
        LedgerDigestService.class,
        IdempotencyService.class,
        RequestFingerprintService.class,
        SecurityConfig.class,
        JwtService.class,
        CurrentTenant.class,
        JsonAuthenticationEntryPoint.class,
        JsonAccessDeniedHandler.class,
        GlobalExceptionHandler.class
})
@TestPropertySource(properties = {
        "app.jwt.secret=test-secret-key-that-is-at-least-32-bytes-long",
        "app.jwt.expiration-seconds=3600",
        "app.jwt.issuer=legatio-team-wallet-test"
})
class WalletControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private BusinessRepository businessRepository;

    @MockBean
    private LedgerEntryRepository ledgerEntryRepository;

    @MockBean
    private LedgerDayCheckpointRepository ledgerDayCheckpointRepository;

    @MockBean
    private IdempotencyRecordRepository idempotencyRecordRepository;

    private Map<String, Business> businesses;
    private Map<String, List<LedgerEntry>> entriesByBusiness;
    private Map<String, IdempotencyRecord> recordsByBusinessAndKey;
    private String tokenA;
    private String tokenB;

    @BeforeEach
    void setUp() {
        reset(businessRepository, ledgerEntryRepository, idempotencyRecordRepository);
        Instant now = Instant.parse("2026-12-20T12:00:00.000Z");
        Business bizA = new Business("biz_a", "Business A", now);
        Business bizB = new Business("biz_b", "Business B", now);
        businesses = new ConcurrentHashMap<>(Map.of("biz_a", bizA, "biz_b", bizB));
        entriesByBusiness = new ConcurrentHashMap<>();
        entriesByBusiness.put("biz_a", new CopyOnWriteArrayList<>());
        entriesByBusiness.put("biz_b", new CopyOnWriteArrayList<>());
        recordsByBusinessAndKey = new ConcurrentHashMap<>();

        tokenA = jwtService.generateToken("usr_a", "biz_a", "a@example.com");
        tokenB = jwtService.generateToken("usr_b", "biz_b", "b@example.com");

        when(businessRepository.findByIdForUpdate(anyString()))
                .thenAnswer(inv -> Optional.ofNullable(businesses.get(inv.getArgument(0, String.class))));

        when(ledgerEntryRepository.calculateBalance(anyString())).thenAnswer(inv -> {
            String businessId = inv.getArgument(0, String.class);
            return entriesByBusiness.getOrDefault(businessId, List.of()).stream()
                    .mapToLong(e -> e.getType() == LedgerEntryType.TOPUP ? e.getAmount() : -e.getAmount())
                    .sum();
        });

        when(ledgerEntryRepository.findLatestForBusinessAndDay(anyString(), anyString(), any()))
                .thenAnswer(inv -> entriesByBusiness.getOrDefault(inv.getArgument(0, String.class), List.of()).stream()
                        .filter(e -> e.getDay().equals(inv.getArgument(1, String.class)))
                        .sorted(Comparator.comparingInt(LedgerEntry::getSeq).reversed())
                        .limit(1)
                        .toList());

        when(ledgerEntryRepository.saveAndFlush(any(LedgerEntry.class))).thenAnswer(inv -> {
            LedgerEntry entry = inv.getArgument(0);
            entriesByBusiness.computeIfAbsent(entry.getBusinessId(), k -> new CopyOnWriteArrayList<>()).add(entry);
            return entry;
        });

        when(idempotencyRecordRepository.findByBusinessIdAndIdempotencyKey(anyString(), anyString()))
                .thenAnswer(inv -> Optional.ofNullable(recordsByBusinessAndKey.get(
                        inv.getArgument(0, String.class) + "|" + inv.getArgument(1, String.class))));

        when(idempotencyRecordRepository.saveAndFlush(any(IdempotencyRecord.class))).thenAnswer(inv -> {
            IdempotencyRecord record = inv.getArgument(0);
            recordsByBusinessAndKey.put(record.getBusinessId() + "|" + record.getIdempotencyKey(), record);
            return record;
        });
    }

    private String newKey() {
        return "key-" + UUID.randomUUID();
    }

    @Test
    void walletEndpointsRequireValidJwt() throws Exception {
        mockMvc.perform(get("/api/wallet"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        mockMvc.perform(post("/api/topups")
                        .header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":100}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        mockMvc.perform(post("/api/spends")
                        .header("Authorization", "Bearer invalid.jwt.token")
                        .header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":100}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void topUpIncreasesBalanceAndSpendDecreasesBalanceWithLocking() throws Exception {
        mockMvc.perform(get("/api/wallet").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(0));

        mockMvc.perform(post("/api/topups")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":100000}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isString())
                .andExpect(jsonPath("$.type").value("TOPUP"))
                .andExpect(jsonPath("$.amount").value(100000))
                .andExpect(jsonPath("$.memo").isEmpty())
                .andExpect(jsonPath("$.createdAt").value(org.hamcrest.Matchers.matchesPattern(
                        "^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z$")));

        mockMvc.perform(get("/api/wallet").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(100000));

        mockMvc.perform(post("/api/spends")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":25000,\"memo\":\"Team lunch\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isString())
                .andExpect(jsonPath("$.type").value("SPEND"))
                .andExpect(jsonPath("$.amount").value(25000))
                .andExpect(jsonPath("$.memo").value("Team lunch"));

        mockMvc.perform(get("/api/wallet").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(75000));

        verify(businessRepository, times(2)).findByIdForUpdate("biz_a");
    }

    @Test
    void spendWithInsufficientFundsReturns409WithoutMutatingBalance() throws Exception {
        mockMvc.perform(post("/api/topups")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":5000}"))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/spends")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":5001,\"memo\":\"Too large\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_FUNDS"))
                .andExpect(jsonPath("$.detail").isString());

        mockMvc.perform(get("/api/wallet").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(5000));

        assertThat(entriesByBusiness.get("biz_a")).hasSize(1);
    }

    @Test
    void acceptsBoundaryAmountsAndMaxLengthMemo() throws Exception {
        mockMvc.perform(post("/api/topups")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":10000000}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.amount").value(10000000));

        String memo140 = "m".repeat(140);
        mockMvc.perform(post("/api/spends")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":1,\"memo\":\"" + memo140 + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.amount").value(1))
                .andExpect(jsonPath("$.memo").value(memo140));

        mockMvc.perform(get("/api/wallet").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(9999999));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"amount\":null}",
            "{\"amount\":0}",
            "{\"amount\":-1}",
            "{\"amount\":10000001}",
            "{\"amount\":100.5}",
            "{\"amount\":100.0}",
            "{\"amount\":\"1000\"}",
            "{\"amount\":true}",
            "{\"amount\":999999999999999999999999999}"
    })
    void rejectsInvalidAmountsWith400Validation(String body) throws Exception {
        mockMvc.perform(post("/api/topups")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION"));

        mockMvc.perform(post("/api/spends")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION"));
    }

    @Test
    void rejectsMemoLongerThan140Characters() throws Exception {
        String memo141 = "x".repeat(141);
        mockMvc.perform(post("/api/spends")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":100,\"memo\":\"" + memo141 + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION"));
    }

    @Test
    void userFromAnotherBusinessCannotReadOrSpendAnotherBusinessWallet() throws Exception {
        mockMvc.perform(post("/api/topups")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":50000}"))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/wallet")
                        .param("businessId", "biz_a")
                        .header("X-Business-Id", "biz_a")
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(0));

        mockMvc.perform(post("/api/spends")
                        .param("businessId", "biz_a")
                        .header("X-Business-Id", "biz_a")
                        .header("Authorization", "Bearer " + tokenB)
                        .header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":100}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_FUNDS"));

        mockMvc.perform(get("/api/wallet").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(50000));
    }

    @Test
    void entryResponseFormatsWholeSecondTimestampWithMilliseconds() throws Exception {
        EntryResponse response = new EntryResponse(
                "ent_1",
                LedgerEntryType.TOPUP,
                1000,
                null,
                null,
                Instant.parse("2026-12-20T18:45:00Z"),
                "2026-12-21",
                1,
                "a".repeat(64),
                "b".repeat(64)
        );
        String json = objectMapper.writeValueAsString(response);
        assertThat(json).contains("\"createdAt\":\"2026-12-20T18:45:00.000Z\"");
        assertThat(json).contains("\"memo\":null");
        assertThat(json).contains("\"refundOf\":null");
        assertThat(json).contains("\"day\":\"2026-12-21\"");
        assertThat(json).contains("\"seq\":1");
    }
}
