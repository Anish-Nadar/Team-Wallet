package com.legatio.wallet.idempotency;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.legatio.wallet.wallet.SpendRequest;
import com.legatio.wallet.wallet.TopupRequest;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RequestFingerprintServiceTest {

    private final RequestFingerprintService service = new RequestFingerprintService(new ObjectMapper());

    @Test
    void producesLowercase64CharSha256HexDeterministically() {
        String h1 = service.fingerprint("POST /api/topups", new TopupRequest(1000L));
        String h2 = service.fingerprint("POST /api/topups", new TopupRequest(1000L));

        assertThat(h1).matches("^[0-9a-f]{64}$");
        assertThat(h1).isEqualTo(h2);
    }

    @Test
    void differentiatesEndpointAndAmount() {
        String topup1000 = service.fingerprint("POST /api/topups", new TopupRequest(1000L));
        String topup2000 = service.fingerprint("POST /api/topups", new TopupRequest(2000L));
        String spend1000 = service.fingerprint("POST /api/spends", new SpendRequest(1000L, null));

        assertThat(topup1000).isNotEqualTo(topup2000);
        assertThat(topup1000).isNotEqualTo(spend1000);
    }

    @Test
    void distinguishesNullEmptyAndLiteralNullMemo() {
        String nullMemo = service.fingerprint("POST /api/spends", new SpendRequest(1000L, null));
        String emptyMemo = service.fingerprint("POST /api/spends", new SpendRequest(1000L, ""));
        String literalNullMemo = service.fingerprint("POST /api/spends", new SpendRequest(1000L, "null"));

        assertThat(nullMemo).isNotEqualTo(emptyMemo);
        assertThat(nullMemo).isNotEqualTo(literalNullMemo);
        assertThat(emptyMemo).isNotEqualTo(literalNullMemo);
    }
}
