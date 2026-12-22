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

@WebMvcTest({WalletController.class, LedgerController.class})
@Import({
        WalletService.class,
        LedgerAuditService.class,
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
class LedgerAuditControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private LedgerDigestService digestService;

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
    private Map<String, LedgerDayCheckpoint> checkpointsByBusinessAndDay;
    private Map<String, IdempotencyRecord> recordsByBusinessAndKey;
    private String tokenA;
    private String tokenB;

    @BeforeEach
    void setUp() {
        reset(businessRepository, ledgerEntryRepository, ledgerDayCheckpointRepository, idempotencyRecordRepository);
        Instant now = Instant.parse("2026-12-20T12:00:00.000Z");
        businesses = new ConcurrentHashMap<>(Map.of(
                "biz_a", new Business("biz_a", "Biz A", now),
                "biz_b", new Business("biz_b", "Biz B", now)
        ));
        entriesByBusiness = new ConcurrentHashMap<>();
        entriesByBusiness.put("biz_a", new CopyOnWriteArrayList<>());
        entriesByBusiness.put("biz_b", new CopyOnWriteArrayList<>());
        checkpointsByBusinessAndDay = new ConcurrentHashMap<>();
        recordsByBusinessAndKey = new ConcurrentHashMap<>();

        tokenA = jwtService.generateToken("usr_a", "biz_a", "a@example.com");
        tokenB = jwtService.generateToken("usr_b", "biz_b", "b@example.com");

        when(businessRepository.findByIdForUpdate(anyString()))
                .thenAnswer(inv -> Optional.ofNullable(businesses.get(inv.getArgument(0, String.class))));
        when(ledgerEntryRepository.calculateBalance(anyString())).thenAnswer(inv ->
                entriesByBusiness.getOrDefault(inv.getArgument(0, String.class), List.of()).stream()
                        .mapToLong(e -> switch (e.getType()) {
                            case TOPUP, REFUND -> e.getAmount();
                            case SPEND -> -e.getAmount();
                        }).sum());
        when(ledgerEntryRepository.findByIdAndBusinessId(anyString(), anyString())).thenAnswer(inv ->
                entriesByBusiness.getOrDefault(inv.getArgument(1, String.class), List.of()).stream()
                        .filter(e -> e.getId().equals(inv.getArgument(0, String.class)))
                        .findFirst());
        when(ledgerEntryRepository.findLatestForBusinessAndDay(anyString(), anyString(), any())).thenAnswer(inv ->
                entriesByBusiness.getOrDefault(inv.getArgument(0, String.class), List.of()).stream()
                        .filter(e -> e.getDay().equals(inv.getArgument(1, String.class)))
                        .sorted(Comparator.comparingInt(LedgerEntry::getSeq).reversed())
                        .limit(1)
                        .toList());
        when(ledgerEntryRepository.findAllByBusinessIdAndDayOrderBySeqAsc(anyString(), anyString())).thenAnswer(inv ->
                entriesByBusiness.getOrDefault(inv.getArgument(0, String.class), List.of()).stream()
                        .filter(e -> e.getDay().equals(inv.getArgument(1, String.class)))
                        .sorted(Comparator.comparingInt(LedgerEntry::getSeq))
                        .toList());
        when(ledgerEntryRepository.saveAndFlush(any(LedgerEntry.class))).thenAnswer(inv -> {
            LedgerEntry entry = inv.getArgument(0);
            entriesByBusiness.computeIfAbsent(entry.getBusinessId(), k -> new CopyOnWriteArrayList<>()).add(entry);
            return entry;
        });
        when(ledgerDayCheckpointRepository.findByBusinessIdAndDay(anyString(), anyString()))
                .thenAnswer(inv -> Optional.ofNullable(checkpointsByBusinessAndDay.get(
                        inv.getArgument(0, String.class) + "|" + inv.getArgument(1, String.class))));
        when(ledgerDayCheckpointRepository.saveAndFlush(any(LedgerDayCheckpoint.class))).thenAnswer(inv -> {
            LedgerDayCheckpoint cp = inv.getArgument(0);
            checkpointsByBusinessAndDay.put(cp.getBusinessId() + "|" + cp.getDay(), cp);
            return cp;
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

    @Test
    void auditEndpointsRequireAuth() throws Exception {
        mockMvc.perform(get("/api/entries/ent_1")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mockMvc.perform(get("/api/ledger")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mockMvc.perform(get("/api/ledger/verify")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void emptyDayLedgerAndVerifyReturnGenesisDigest() throws Exception {
        String genesis = digestService.genesisDigest("biz_a", "2026-12-21");

        mockMvc.perform(get("/api/ledger").param("day", "2026-12-21").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.day").value("2026-12-21"))
                .andExpect(jsonPath("$.entries").isEmpty());

        mockMvc.perform(get("/api/ledger/verify").param("day", "2026-12-21").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.day").value("2026-12-21"))
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.count").value(0))
                .andExpect(jsonPath("$.lastDigest").value(genesis))
                .andExpect(jsonPath("$.firstBadEntryId").isEmpty());
    }

    @Test
    void chainsEntriesPerIstDayAndVerifiesAndIsolatesTenants() throws Exception {
        MvcResult rDay1 = mockMvc.perform(post("/api/topups")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "k1")
                        .header("X-Clock", "2026-12-20T18:29:59.999Z")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":10000}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.day").value("2026-12-20"))
                .andExpect(jsonPath("$.seq").value(1))
                .andExpect(jsonPath("$.previousDigest").value(digestService.genesisDigest("biz_a", "2026-12-20")))
                .andReturn();

        MvcResult rDay2First = mockMvc.perform(post("/api/topups")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "k2")
                        .header("X-Clock", "2026-12-20T18:30:00.000Z")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":5000}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.day").value("2026-12-21"))
                .andExpect(jsonPath("$.seq").value(1))
                .andExpect(jsonPath("$.previousDigest").value(digestService.genesisDigest("biz_a", "2026-12-21")))
                .andReturn();

        String firstDay2Digest = objectMapper.readTree(rDay2First.getResponse().getContentAsString()).get("digest").asText();
        String entryDay1Id = objectMapper.readTree(rDay1.getResponse().getContentAsString()).get("id").asText();

        MvcResult rDay2Second = mockMvc.perform(post("/api/spends")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "k3")
                        .header("X-Clock", "2026-12-20T18:45:00.000Z")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":2000,\"memo\":\"tea\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.day").value("2026-12-21"))
                .andExpect(jsonPath("$.seq").value(2))
                .andExpect(jsonPath("$.previousDigest").value(firstDay2Digest))
                .andReturn();

        JsonNode secondJson = objectMapper.readTree(rDay2Second.getResponse().getContentAsString());

        mockMvc.perform(get("/api/entries/" + entryDay1Id).header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(entryDay1Id));

        mockMvc.perform(get("/api/entries/" + entryDay1Id).header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        mockMvc.perform(get("/api/ledger").param("day", "2026-12-21").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.entries[0].seq").value(1))
                .andExpect(jsonPath("$.entries[1].seq").value(2));

        mockMvc.perform(get("/api/ledger/verify").param("day", "2026-12-21").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.count").value(2))
                .andExpect(jsonPath("$.lastDigest").value(secondJson.get("digest").asText()))
                .andExpect(jsonPath("$.firstBadEntryId").isEmpty());
    }

    @Test
    void rejectsInvalidXClockAndInvalidDayParam() throws Exception {
        mockMvc.perform(post("/api/topups")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("Idempotency-Key", "bad-clock-" + UUID.randomUUID())
                        .header("X-Clock", "2026-12-20T18:45:00+05:30")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":100}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION"));

        mockMvc.perform(get("/api/ledger").param("day", "2026-02-30").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION"));

        mockMvc.perform(get("/api/ledger/verify").param("day", "invalid").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION"));
    }

    @Test
    void verifyDetectsTamperedEntryAndSubMillisecondTimestamp() throws Exception {
        Business bizA = businesses.get("biz_a");
        String day = "2026-12-21";
        String genesis = digestService.genesisDigest("biz_a", day);
        Instant goodTs = Instant.parse("2026-12-20T18:45:00.000Z");
        String d1 = digestService.entryDigest(genesis, "ent_1", LedgerEntryType.TOPUP, 1000, goodTs, "biz_a");

        // Sub-millisecond tampering even with matching formatted digest
        Instant subMsTs = Instant.parse("2026-12-20T18:45:00.000500Z");
        LedgerEntry tampered = new LedgerEntry("ent_1", bizA, LedgerEntryType.TOPUP, 1000, null, null, subMsTs, day, 1, genesis, d1);
        entriesByBusiness.get("biz_a").add(tampered);

        mockMvc.perform(get("/api/ledger/verify").param("day", day).header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.count").value(1))
                .andExpect(jsonPath("$.firstBadEntryId").value("ent_1"));

        assertThat(entriesByBusiness.get("biz_a")).hasSize(1);
    }

    @Test
    void verifyDetectsFinalEntryDeletionAllEntriesDeletedMissingCheckpointAndAlteredCheckpoint() throws Exception {
        Business bizA = businesses.get("biz_a");
        String day = "2026-12-21";
        String genesis = digestService.genesisDigest("biz_a", day);
        Instant t1 = Instant.parse("2026-12-20T18:45:00.000Z");
        Instant t2 = Instant.parse("2026-12-20T18:46:00.000Z");
        String d1 = digestService.entryDigest(genesis, "ent_1", LedgerEntryType.TOPUP, 1000, t1, "biz_a");
        String d2 = digestService.entryDigest(d1, "ent_2", LedgerEntryType.SPEND, 500, t2, "biz_a");
        LedgerEntry e1 = new LedgerEntry("ent_1", bizA, LedgerEntryType.TOPUP, 1000, null, null, t1, day, 1, genesis, d1);
        LedgerEntry e2 = new LedgerEntry("ent_2", bizA, LedgerEntryType.SPEND, 500, null, null, t2, day, 2, d1, d2);

        // 1. Final entry deleted while checkpoint expects 2 entries (last=ent_2)
        entriesByBusiness.get("biz_a").add(e1);
        checkpointsByBusinessAndDay.put("biz_a|" + day, new LedgerDayCheckpoint("biz_a", day, 2, "ent_2", d2, t2));
        mockMvc.perform(get("/api/ledger/verify").param("day", day).header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.count").value(1))
                .andExpect(jsonPath("$.firstBadEntryId").value("ent_2"));

        // 2. All entries deleted while checkpoint remains
        entriesByBusiness.get("biz_a").clear();
        mockMvc.perform(get("/api/ledger/verify").param("day", day).header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.count").value(0))
                .andExpect(jsonPath("$.lastDigest").value(genesis))
                .andExpect(jsonPath("$.firstBadEntryId").value("ent_2"));

        // 3. Checkpoint row deleted while entries exist
        entriesByBusiness.get("biz_a").addAll(List.of(e1, e2));
        checkpointsByBusinessAndDay.clear();
        mockMvc.perform(get("/api/ledger/verify").param("day", day).header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.count").value(2))
                .andExpect(jsonPath("$.firstBadEntryId").value("ent_2"));

        // 4. Checkpoint lastDigest altered
        checkpointsByBusinessAndDay.put("biz_a|" + day, new LedgerDayCheckpoint("biz_a", day, 2, "ent_2", "f".repeat(64), t2));
        mockMvc.perform(get("/api/ledger/verify").param("day", day).header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.firstBadEntryId").value("ent_2"));

        // 5. Valid checkpoint passes
        checkpointsByBusinessAndDay.put("biz_a|" + day, new LedgerDayCheckpoint("biz_a", day, 2, "ent_2", d2, t2));
        mockMvc.perform(get("/api/ledger/verify").param("day", day).header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.count").value(2))
                .andExpect(jsonPath("$.lastDigest").value(d2))
                .andExpect(jsonPath("$.firstBadEntryId").isEmpty());
    }
}
