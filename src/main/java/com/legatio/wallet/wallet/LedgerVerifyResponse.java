package com.legatio.wallet.wallet;

public record LedgerVerifyResponse(
        String day,
        boolean ok,
        int count,
        String lastDigest,
        String firstBadEntryId
) {
}
