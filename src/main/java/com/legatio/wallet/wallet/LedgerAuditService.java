package com.legatio.wallet.wallet;

import com.legatio.wallet.common.error.ApiException;
import com.legatio.wallet.common.error.ErrorCode;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class LedgerAuditService {

    private static final int MAX_ENTRY_ID_LENGTH = 64;

    private final LedgerEntryRepository ledgerEntryRepository;
    private final LedgerTimeService ledgerTimeService;
    private final LedgerDigestService ledgerDigestService;

    public LedgerAuditService(
            LedgerEntryRepository ledgerEntryRepository,
            LedgerTimeService ledgerTimeService,
            LedgerDigestService ledgerDigestService
    ) {
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.ledgerTimeService = ledgerTimeService;
        this.ledgerDigestService = ledgerDigestService;
    }

    @Transactional(readOnly = true)
    public EntryResponse getEntry(String businessId, String entryId) {
        if (entryId == null || entryId.isBlank() || entryId.length() > MAX_ENTRY_ID_LENGTH) {
            throw notFound();
        }
        LedgerEntry entry = ledgerEntryRepository.findByIdAndBusinessId(entryId, businessId)
                .orElseThrow(this::notFound);
        return EntryResponse.from(entry);
    }

    @Transactional(readOnly = true)
    public LedgerResponse getLedger(String businessId, String dayParam) {
        String day = ledgerTimeService.resolveQueryDay(dayParam);
        List<EntryResponse> entries = ledgerEntryRepository
                .findAllByBusinessIdAndDayOrderBySeqAsc(businessId, day)
                .stream()
                .map(EntryResponse::from)
                .toList();
        return new LedgerResponse(day, entries);
    }

    @Transactional(readOnly = true)
    public LedgerVerifyResponse verifyLedger(String businessId, String dayParam) {
        String day = ledgerTimeService.resolveQueryDay(dayParam);
        String genesis = ledgerDigestService.genesisDigest(businessId, day);
        List<LedgerEntry> entries = ledgerEntryRepository
                .findAllByBusinessIdAndDayOrderBySeqAsc(businessId, day);

        if (entries.isEmpty()) {
            return new LedgerVerifyResponse(day, true, 0, genesis, null);
        }

        String reportedLastDigest = entries.getLast().getDigest();
        String expectedPrevious = genesis;
        int expectedSeq = 1;

        for (LedgerEntry entry : entries) {
            if (!isEntryValid(entry, businessId, day, expectedSeq, expectedPrevious)) {
                return new LedgerVerifyResponse(day, false, entries.size(), reportedLastDigest, entry.getId());
            }
            expectedPrevious = entry.getDigest();
            expectedSeq++;
        }

        return new LedgerVerifyResponse(day, true, entries.size(), reportedLastDigest, null);
    }

    private boolean isEntryValid(
            LedgerEntry entry,
            String businessId,
            String day,
            int expectedSeq,
            String expectedPrevious
    ) {
        if (entry.getSeq() != expectedSeq) {
            return false;
        }
        if (!day.equals(entry.getDay())) {
            return false;
        }
        if (entry.getCreatedAt().getNano() % 1_000_000 != 0) {
            return false;
        }
        if (!day.equals(ledgerTimeService.dayOf(entry.getCreatedAt()))) {
            return false;
        }
        if (!expectedPrevious.equals(entry.getPreviousDigest())) {
            return false;
        }
        String expectedDigest = ledgerDigestService.entryDigest(
                expectedPrevious,
                entry.getId(),
                entry.getType(),
                entry.getAmount(),
                entry.getCreatedAt(),
                businessId
        );
        return expectedDigest.equals(entry.getDigest());
    }

    private ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, ErrorCode.NOT_FOUND, "Resource not found");
    }
}
