package com.legatio.wallet.wallet;

import com.fasterxml.jackson.databind.JsonNode;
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
import org.springframework.test.web.servlet.MvcResult;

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
class WalletRefundControllerTest {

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
                    .mapToLong(e -> switch (e.getType()) {
                        case TOPUP, REFUND -> e.getAmount();
                        case SPEND -> -e.getAmount();
                    })
                    .sum();
        });

        when(ledgerEntryRepository.findByIdAndBusinessId(anyString(), anyString())).thenAnswer(inv -> {
            String id = inv.getArgument(0, String.class);
            String businessId = inv.getArgument(1, String.class);
            return entriesByBusiness.getOrDefault(businessId, List.of()).stream()
                    .filter(e -> e.getId().equals(id))
                    .findFirst();
        });

        when(ledgerEntryRepository.sumRefundedAmountForSpend(anyString(), anyString())).thenAnswer(inv -> {
            String businessId = inv.getArgument(0, String.class);
            String spendId = inv.getArgument(1, String.class);
            return entriesByBusiness.getOrDefault(businessId, List.of()).stream()
                    .filter(e -> e.getType() == LedgerEntryType.REFUND && spendId.equals(e.getRefundOfId()))
                    .mapToLong(LedgerEntry::getAmount)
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

    private JsonNode createTopup(String token, long amount) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/topups")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":" + amount + "}"))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString());
    }

    private JsonNode createSpend(String token, long amount, String memo) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/spends")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":" + amount + ",\"memo\":\"" + memo + "\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString());
    }

    @Test
    void fullRefundCreditsWalletAndLinksOriginalSpend() throws Exception {
        createTopup(tokenA, 20000);
        String spendId = createSpend(tokenA, 8000, "lunch").get("id").asText();

        mockMvc.perform(post("/api/spends/" + spendId + "/refunds")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "ref-full-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":8000}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isString())
                .andExpect(jsonPath("$.type").value("REFUND"))
                .andExpect(jsonPath("$.amount").value(8000))
                .andExpect(jsonPath("$.memo").isEmpty())
                .andExpect(jsonPath("$.refundOf").value(spendId))
                .andExpect(jsonPath("$.createdAt").value(org.hamcrest.Matchers.matchesPattern(
                        "^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z$")));

        mockMvc.perform(get("/api/wallet").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(20000));

        assertThat(entriesByBusiness.get("biz_a")).hasSize(3);
    }

    @Test
    void multiplePartialRefundsAllowedUpToSpendTotalThenRejected() throws Exception {
        createTopup(tokenA, 10000);
        String spendId = createSpend(tokenA, 10000, "equipment").get("id").asText();

        mockMvc.perform(post("/api/spends/" + spendId + "/refunds")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "part-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":3000}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.refundOf").value(spendId));

        mockMvc.perform(post("/api/spends/" + spendId + "/refunds")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "part-2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":7000}"))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/spends/" + spendId + "/refunds")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "part-3")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":1}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REFUND_EXCEEDS_SPEND"));

        mockMvc.perform(get("/api/wallet").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(10000));
    }

    @Test
    void refundOfTopupRefundNonexistentOrCrossBusinessReturnsIdentical404NotFound() throws Exception {
        JsonNode topup = createTopup(tokenA, 10000);
        JsonNode spendA = createSpend(tokenA, 5000, "a-spend");
        MvcResult refundRes = mockMvc.perform(post("/api/spends/" + spendA.get("id").asText() + "/refunds")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":1000}"))
                .andExpect(status().isCreated())
                .andReturn();
        String refundId = objectMapper.readTree(refundRes.getResponse().getContentAsString()).get("id").asText();

        MvcResult topupRefund = mockMvc.perform(post("/api/spends/" + topup.get("id").asText() + "/refunds")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":100}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andReturn();

        MvcResult refundOfRefund = mockMvc.perform(post("/api/spends/" + refundId + "/refunds")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":100}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andReturn();

        MvcResult nonexistent = mockMvc.perform(post("/api/spends/ent_missing/refunds")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":100}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andReturn();

        MvcResult crossBiz = mockMvc.perform(post("/api/spends/" + spendA.get("id").asText() + "/refunds")
                        .header("Authorization", "Bearer " + tokenB)
                        .header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":100}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andReturn();

        String expected = nonexistent.getResponse().getContentAsString();
        assertThat(topupRefund.getResponse().getContentAsString()).isEqualTo(expected);
        assertThat(refundOfRefund.getResponse().getContentAsString()).isEqualTo(expected);
        assertThat(crossBiz.getResponse().getContentAsString()).isEqualTo(expected);
    }

    @Test
    void refundSupportsIdempotencyReplayMismatchAndCrossEndpointRejection() throws Exception {
        createTopup(tokenA, 20000);
        String spend1 = createSpend(tokenA, 5000, "s1").get("id").asText();
        String spend2 = createSpend(tokenA, 5000, "s2").get("id").asText();

        MvcResult first = mockMvc.perform(post("/api/spends/" + spend1 + "/refunds")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "idem-ref")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":2000}"))
                .andExpect(status().isCreated())
                .andReturn();

        MvcResult replay = mockMvc.perform(post("/api/spends/" + spend1 + "/refunds")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "idem-ref")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"amount\" : 2000 }"))
                .andExpect(status().isCreated())
                .andReturn();

        assertThat(objectMapper.readTree(replay.getResponse().getContentAsString()))
                .isEqualTo(objectMapper.readTree(first.getResponse().getContentAsString()));

        mockMvc.perform(post("/api/spends/" + spend1 + "/refunds")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "idem-ref")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":3000}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_MISMATCH"));

        mockMvc.perform(post("/api/spends/" + spend2 + "/refunds")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "idem-ref")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":2000}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_MISMATCH"));

        mockMvc.perform(post("/api/topups")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "idem-ref")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":2000}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_MISMATCH"));
    }

    @Test
    void failedRefundExceedsSpendReplays409AndDoesNotMutateBalance() throws Exception {
        createTopup(tokenA, 5000);
        String spendId = createSpend(tokenA, 5000, "item").get("id").asText();

        MvcResult firstFail = mockMvc.perform(post("/api/spends/" + spendId + "/refunds")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "ref-fail-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":5001}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REFUND_EXCEEDS_SPEND"))
                .andReturn();

        MvcResult secondFail = mockMvc.perform(post("/api/spends/" + spendId + "/refunds")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "ref-fail-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":5001}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REFUND_EXCEEDS_SPEND"))
                .andReturn();

        assertThat(objectMapper.readTree(secondFail.getResponse().getContentAsString()))
                .isEqualTo(objectMapper.readTree(firstFail.getResponse().getContentAsString()));

        mockMvc.perform(get("/api/wallet").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(0));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"amount\":0}", "{\"amount\":-1}", "{\"amount\":10000001}", "{\"amount\":10.5}", "{\"amount\":\"10\"}"})
    void refundRejectsInvalidAmounts(String body) throws Exception {
        mockMvc.perform(post("/api/spends/ent_any/refunds")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION"));
    }

    @Test
    void refundRequiresAuthAndIdempotencyKey() throws Exception {
        mockMvc.perform(post("/api/spends/ent_any/refunds")
                        .header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":100}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        mockMvc.perform(post("/api/spends/ent_any/refunds")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":100}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION"));
    }
}
