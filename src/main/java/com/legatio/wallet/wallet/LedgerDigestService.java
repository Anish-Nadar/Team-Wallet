package com.legatio.wallet.wallet;

import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;

@Service
public class LedgerDigestService {

    private final LedgerTimeService ledgerTimeService;

    public LedgerDigestService(LedgerTimeService ledgerTimeService) {
        this.ledgerTimeService = ledgerTimeService;
    }

    public String genesisDigest(String businessId, String day) {
        return sha256Hex("genesis\n" + businessId + "\n" + day);
    }

    public String entryDigest(
            String previousDigest,
            String id,
            LedgerEntryType type,
            long amount,
            Instant createdAt,
            String businessId
    ) {
        String createdAtText = ledgerTimeService.formatUtcMillis(createdAt);
        String canonical = previousDigest + "\n"
                + id + "\n"
                + type.name() + "\n"
                + amount + "\n"
                + createdAtText + "\n"
                + businessId;
        return sha256Hex(canonical);
    }

    private String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm not available", ex);
        }
    }
}
