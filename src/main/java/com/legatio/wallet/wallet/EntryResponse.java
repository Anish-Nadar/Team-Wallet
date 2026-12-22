package com.legatio.wallet.wallet;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.Instant;

public record EntryResponse(
        String id,
        LedgerEntryType type,
        long amount,
        String memo,
        String refundOf,
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", timezone = "UTC")
        Instant createdAt,
        String day,
        int seq,
        String previousDigest,
        String digest
) {
    public static EntryResponse from(LedgerEntry entry) {
        return new EntryResponse(
                entry.getId(),
                entry.getType(),
                entry.getAmount(),
                entry.getMemo(),
                entry.getRefundOfId(),
                entry.getCreatedAt(),
                entry.getDay(),
                entry.getSeq(),
                entry.getPreviousDigest(),
                entry.getDigest()
        );
    }
}
