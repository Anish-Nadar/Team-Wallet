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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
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
class WalletIdempotencyControllerTest {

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
                        recordKey(inv.getArgument(0, String.class), inv.getArgument(1, String.class)))));

        when(idempotencyRecordRepository.saveAndFlush(any(IdempotencyRecord.class))).thenAnswer(inv -> {
            IdempotencyRecord record = inv.getArgument(0);
            recordsByBusinessAndKey.put(recordKey(record.getBusinessId(), record.getIdempotencyKey()), record);
            return record;
        });
    }

    private String recordKey(String businessId, String key) {
        return businessId + "|" + key;
    }

    @Test
    void duplicateTopupReplaysExactResponseWithoutDoubleCredit() throws Exception {
        MvcResult first = mockMvc.perform(post("/api/topups")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "top-dup-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":10000}"))
                .andExpect(status().isCreated())
                .andReturn();

        MvcResult replay = mockMvc.perform(post("/api/topups")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "top-dup-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"amount\" : 10000 }"))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode firstJson = objectMapper.readTree(first.getResponse().getContentAsString());
        JsonNode replayJson = objectMapper.readTree(replay.getResponse().getContentAsString());
        assertThat(replayJson).isEqualTo(firstJson);
        assertThat(entriesByBusiness.get("biz_a")).hasSize(1);

        mockMvc.perform(get("/api/wallet").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(10000));
    }

    @Test
    void duplicateSpendReplaysExactResponseWithoutDoubleDebit() throws Exception {
        mockMvc.perform(post("/api/topups")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "seed-topup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":10000}"))
                .andExpect(status().isCreated());

        MvcResult first = mockMvc.perform(post("/api/spends")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "spend-dup-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":3000,\"memo\":\"coffee\"}"))
                .andExpect(status().isCreated())
                .andReturn();

        MvcResult replay = mockMvc.perform(post("/api/spends")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "spend-dup-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"memo\":\"coffee\",\"amount\":3000}"))
                .andExpect(status().isCreated())
                .andReturn();

        assertThat(objectMapper.readTree(replay.getResponse().getContentAsString()))
                .isEqualTo(objectMapper.readTree(first.getResponse().getContentAsString()));
        assertThat(entriesByBusiness.get("biz_a")).hasSize(2);

        mockMvc.perform(get("/api/wallet").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(7000));
    }

    @Test
    void sameKeyWithDifferentPayloadOrEndpointReturns422IdempotencyMismatch() throws Exception {
        mockMvc.perform(post("/api/topups")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "shared-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":1000}"))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/topups")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "shared-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":2000}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_MISMATCH"));

        mockMvc.perform(post("/api/spends")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "shared-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":1000}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_MISMATCH"));

        assertThat(entriesByBusiness.get("biz_a")).hasSize(1);
    }

    @Test
    void missingOrInvalidIdempotencyKeyReturns400Validation() throws Exception {
        mockMvc.perform(post("/api/topups")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":100}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION"));

        mockMvc.perform(post("/api/spends")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "   ")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":100}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION"));

        mockMvc.perform(post("/api/topups")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "k".repeat(65))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":100}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION"));

        verify(businessRepository, never()).findByIdForUpdate(anyString());
        assertThat(recordsByBusinessAndKey).isEmpty();
    }

    @Test
    void acceptsBoundaryKeyLengthsOf1And64Characters() throws Exception {
        mockMvc.perform(post("/api/topups")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "a")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":100}"))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/topups")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "k".repeat(64))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":100}"))
                .andExpect(status().isCreated());
    }

    @Test
    void idempotencyKeysAreScopedPerBusiness() throws Exception {
        MvcResult bizA = mockMvc.perform(post("/api/topups")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "same-key-across-biz")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":1000}"))
                .andExpect(status().isCreated())
                .andReturn();

        MvcResult bizB = mockMvc.perform(post("/api/topups")
                        .header("Authorization", "Bearer " + tokenB)
                        .header("Idempotency-Key", "same-key-across-biz")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":5000}"))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode aJson = objectMapper.readTree(bizA.getResponse().getContentAsString());
        JsonNode bJson = objectMapper.readTree(bizB.getResponse().getContentAsString());
        assertThat(aJson.get("id").asText()).isNotEqualTo(bJson.get("id").asText());
        assertThat(aJson.get("amount").asLong()).isEqualTo(1000);
        assertThat(bJson.get("amount").asLong()).isEqualTo(5000);
    }

    @Test
    void failedInsufficientFundsSpendIsPersistedAndReplayedEvenAfterTopup() throws Exception {
        MvcResult firstFail = mockMvc.perform(post("/api/spends")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "fail-spend-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":5000,\"memo\":\"overdraft\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_FUNDS"))
                .andReturn();

        mockMvc.perform(post("/api/topups")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "later-topup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":10000}"))
                .andExpect(status().isCreated());

        MvcResult replayedFail = mockMvc.perform(post("/api/spends")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "fail-spend-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":5000,\"memo\":\"overdraft\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_FUNDS"))
                .andReturn();

        assertThat(objectMapper.readTree(replayedFail.getResponse().getContentAsString()))
                .isEqualTo(objectMapper.readTree(firstFail.getResponse().getContentAsString()));

        mockMvc.perform(get("/api/wallet").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(10000));
    }

    @Test
    void unexpectedFailureRollsBackWithoutCallingSaveResponse() throws Exception {
        when(ledgerEntryRepository.saveAndFlush(any(LedgerEntry.class)))
                .thenThrow(new RuntimeException("Simulated DB outage"));

        mockMvc.perform(post("/api/topups")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "err-topup-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":1000}"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));

        verify(idempotencyRecordRepository, never()).saveAndFlush(any(IdempotencyRecord.class));
        assertThat(recordsByBusinessAndKey).isEmpty();
    }
}
