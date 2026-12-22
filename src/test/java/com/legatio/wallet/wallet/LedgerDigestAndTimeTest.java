package com.legatio.wallet.wallet;

import com.legatio.wallet.common.error.ApiException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LedgerDigestAndTimeTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-20T18:45:00.123456Z");
    private final LedgerTimeService timeService = new LedgerTimeService(Clock.fixed(FIXED_NOW, ZoneOffset.UTC));
    private final LedgerDigestService digestService = new LedgerDigestService(timeService);

    @Test
    void matchesAssessmentPdfSection4WorkedExampleExactly() {
        Instant createdAt = timeService.resolveWriteInstant("2026-12-20T18:45:00.000Z");
        String day = timeService.dayOf(createdAt);
        assertThat(day).isEqualTo("2026-12-21");

        String genesis = digestService.genesisDigest("biz_demo", day);
        assertThat(genesis).isEqualTo("354c36834472c1f48a796d9a2cc807d6eb8c08280118585712572ef64795b114");

        String entryDigest = digestService.entryDigest(
                genesis,
                "ent_001",
                LedgerEntryType.TOPUP,
                100000L,
                createdAt,
                "biz_demo"
        );
        assertThat(entryDigest).isEqualTo("9da402d550c532b7fc85358ce15b50c1760b14408bf3ffb5ca7d2e84dd5b821b");
    }

    @Test
    void convertsUtcToIstDayAcrossMidnightAndYearBoundaries() {
        assertThat(timeService.dayOf(Instant.parse("2026-12-20T18:29:59.999Z"))).isEqualTo("2026-12-20");
        assertThat(timeService.dayOf(Instant.parse("2026-12-20T18:30:00.000Z"))).isEqualTo("2026-12-21");
        assertThat(timeService.dayOf(Instant.parse("2026-12-31T18:29:59.999Z"))).isEqualTo("2026-12-31");
        assertThat(timeService.dayOf(Instant.parse("2026-12-31T18:30:00.000Z"))).isEqualTo("2027-01-01");
    }

    @Test
    void resolvesWriteInstantWithTruncationAndDefaultClock() {
        assertThat(timeService.resolveWriteInstant(null))
                .isEqualTo(Instant.parse("2026-12-20T18:45:00.123Z"));
        assertThat(timeService.resolveWriteInstant("2026-12-20T18:45:00Z"))
                .isEqualTo(Instant.parse("2026-12-20T18:45:00.000Z"));
        assertThat(timeService.resolveWriteInstant("2026-12-20T18:45:00.987654Z"))
                .isEqualTo(Instant.parse("2026-12-20T18:45:00.987Z"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "   ",
            "2026-12-20T18:45:00",
            "2026-12-20T18:45:00+05:30",
            "2026-12-20T18:45:00+00:00",
            "2026-13-45T00:00:00Z",
            "not-a-timestamp"
    })
    void rejectsInvalidXClockHeader(String value) {
        assertThatThrownBy(() -> timeService.resolveWriteInstant(value))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("X-Clock");
    }

    @Test
    void resolvesQueryDayDefaultingToIstTodayAndRejectsInvalidDates() {
        assertThat(timeService.resolveQueryDay(null)).isEqualTo("2026-12-21");
        assertThat(timeService.resolveQueryDay("2026-12-20")).isEqualTo("2026-12-20");

        for (String bad : new String[]{"", "2026-1-1", "2026-02-30", "2026-13-01", "20-12-2026"}) {
            assertThatThrownBy(() -> timeService.resolveQueryDay(bad))
                    .isInstanceOf(ApiException.class);
        }
    }

    @Test
    void digestChangesWhenAnyProtectedFieldChanges() {
        String genesis = digestService.genesisDigest("biz_a", "2026-12-21");
        Instant ts = Instant.parse("2026-12-20T18:45:00.000Z");
        String base = digestService.entryDigest(genesis, "ent_1", LedgerEntryType.TOPUP, 1000, ts, "biz_a");

        assertThat(digestService.genesisDigest("biz_b", "2026-12-21")).isNotEqualTo(genesis);
        assertThat(digestService.genesisDigest("biz_a", "2026-12-22")).isNotEqualTo(genesis);
        assertThat(digestService.entryDigest("0".repeat(64), "ent_1", LedgerEntryType.TOPUP, 1000, ts, "biz_a")).isNotEqualTo(base);
        assertThat(digestService.entryDigest(genesis, "ent_2", LedgerEntryType.TOPUP, 1000, ts, "biz_a")).isNotEqualTo(base);
        assertThat(digestService.entryDigest(genesis, "ent_1", LedgerEntryType.SPEND, 1000, ts, "biz_a")).isNotEqualTo(base);
        assertThat(digestService.entryDigest(genesis, "ent_1", LedgerEntryType.TOPUP, 1001, ts, "biz_a")).isNotEqualTo(base);
        assertThat(digestService.entryDigest(genesis, "ent_1", LedgerEntryType.TOPUP, 1000, ts.plusMillis(1), "biz_a")).isNotEqualTo(base);
        assertThat(digestService.entryDigest(genesis, "ent_1", LedgerEntryType.TOPUP, 1000, ts, "biz_b")).isNotEqualTo(base);
    }
}
