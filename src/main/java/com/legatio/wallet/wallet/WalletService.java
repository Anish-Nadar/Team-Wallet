package com.legatio.wallet.wallet;

import com.legatio.wallet.business.Business;
import com.legatio.wallet.business.BusinessRepository;
import com.legatio.wallet.common.error.ApiException;
import com.legatio.wallet.common.error.ErrorCode;
import com.legatio.wallet.common.error.ErrorResponse;
import com.legatio.wallet.idempotency.IdempotencyResult;
import com.legatio.wallet.idempotency.IdempotencyService;
import com.legatio.wallet.idempotency.RequestFingerprintService;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

@Service
public class WalletService {

    static final String TOPUPS_ENDPOINT = "POST /api/topups";
    static final String SPENDS_ENDPOINT = "POST /api/spends";
    private static final int MAX_ENTRY_ID_LENGTH = 64;

    private final BusinessRepository businessRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final LedgerDayCheckpointRepository checkpointRepository;
    private final IdempotencyService idempotencyService;
    private final RequestFingerprintService requestFingerprintService;
    private final LedgerTimeService ledgerTimeService;
    private final LedgerDigestService ledgerDigestService;

    public WalletService(
            BusinessRepository businessRepository,
            LedgerEntryRepository ledgerEntryRepository,
            LedgerDayCheckpointRepository checkpointRepository,
            IdempotencyService idempotencyService,
            RequestFingerprintService requestFingerprintService,
            LedgerTimeService ledgerTimeService,
            LedgerDigestService ledgerDigestService
    ) {
        this.businessRepository = businessRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.checkpointRepository = checkpointRepository;
        this.idempotencyService = idempotencyService;
        this.requestFingerprintService = requestFingerprintService;
        this.ledgerTimeService = ledgerTimeService;
        this.ledgerDigestService = ledgerDigestService;
    }

    @Transactional(readOnly = true)
    public WalletResponse getBalance(String businessId) {
        long balance = ledgerEntryRepository.calculateBalance(businessId);
        return new WalletResponse(balance);
    }

    @Transactional
    public IdempotencyResult topUp(
            String businessId,
            String rawIdempotencyKey,
            String xClockHeader,
            TopupRequest request
    ) {
        String idempotencyKey = idempotencyService.validateKey(rawIdempotencyKey);
        Instant now = ledgerTimeService.resolveWriteInstant(xClockHeader);
        String requestHash = requestFingerprintService.fingerprint(TOPUPS_ENDPOINT, request);

        Business business = lockBusiness(businessId);
        Optional<IdempotencyResult> existing = idempotencyService
                .findReplayOrThrowMismatch(businessId, idempotencyKey, requestHash);
        if (existing.isPresent()) {
            return existing.get();
        }

        EntryResponse entry = appendEntry(business, LedgerEntryType.TOPUP, request.amount(), null, null, now);
        return idempotencyService.saveResponse(
                business,
                idempotencyKey,
                TOPUPS_ENDPOINT,
                requestHash,
                HttpStatus.CREATED.value(),
                entry
        );
    }

    @Transactional
    public IdempotencyResult spend(
            String businessId,
            String rawIdempotencyKey,
            String xClockHeader,
            SpendRequest request
    ) {
        String idempotencyKey = idempotencyService.validateKey(rawIdempotencyKey);
        Instant now = ledgerTimeService.resolveWriteInstant(xClockHeader);
        String requestHash = requestFingerprintService.fingerprint(SPENDS_ENDPOINT, request);

        Business business = lockBusiness(businessId);
        Optional<IdempotencyResult> existing = idempotencyService
                .findReplayOrThrowMismatch(businessId, idempotencyKey, requestHash);
        if (existing.isPresent()) {
            return existing.get();
        }

        long currentBalance = ledgerEntryRepository.calculateBalance(businessId);
        if (currentBalance < request.amount()) {
            ErrorResponse error = new ErrorResponse(
                    ErrorCode.INSUFFICIENT_FUNDS.name(),
                    "Insufficient wallet balance"
            );
            return idempotencyService.saveResponse(
                    business,
                    idempotencyKey,
                    SPENDS_ENDPOINT,
                    requestHash,
                    HttpStatus.CONFLICT.value(),
                    error
            );
        }

        EntryResponse entry = appendEntry(business, LedgerEntryType.SPEND, request.amount(), request.memo(), null, now);
        return idempotencyService.saveResponse(
                business,
                idempotencyKey,
                SPENDS_ENDPOINT,
                requestHash,
                HttpStatus.CREATED.value(),
                entry
        );
    }

    @Transactional
    public IdempotencyResult refund(
            String businessId,
            String spendId,
            String rawIdempotencyKey,
            String xClockHeader,
            RefundRequest request
    ) {
        String idempotencyKey = idempotencyService.validateKey(rawIdempotencyKey);
        Instant now = ledgerTimeService.resolveWriteInstant(xClockHeader);
        if (spendId == null || spendId.isBlank() || spendId.length() > MAX_ENTRY_ID_LENGTH) {
            throw new ApiException(HttpStatus.NOT_FOUND, ErrorCode.NOT_FOUND, "Resource not found");
        }
        String endpoint = "POST /api/spends/" + spendId + "/refunds";
        String requestHash = requestFingerprintService.fingerprint(endpoint, request);

        Business business = lockBusiness(businessId);
        Optional<IdempotencyResult> existing = idempotencyService
                .findReplayOrThrowMismatch(businessId, idempotencyKey, requestHash);
        if (existing.isPresent()) {
            return existing.get();
        }

        Optional<LedgerEntry> target = ledgerEntryRepository.findByIdAndBusinessId(spendId, businessId);
        if (target.isEmpty() || target.get().getType() != LedgerEntryType.SPEND) {
            ErrorResponse notFound = new ErrorResponse(ErrorCode.NOT_FOUND.name(), "Resource not found");
            return idempotencyService.saveResponse(
                    business,
                    idempotencyKey,
                    endpoint,
                    requestHash,
                    HttpStatus.NOT_FOUND.value(),
                    notFound
            );
        }

        LedgerEntry spend = target.get();
        long alreadyRefunded = ledgerEntryRepository.sumRefundedAmountForSpend(businessId, spend.getId());
        long remaining = spend.getAmount() - alreadyRefunded;
        if (request.amount() > remaining) {
            ErrorResponse exceeds = new ErrorResponse(
                    ErrorCode.REFUND_EXCEEDS_SPEND.name(),
                    "Refund amount exceeds remaining refundable spend amount"
            );
            return idempotencyService.saveResponse(
                    business,
                    idempotencyKey,
                    endpoint,
                    requestHash,
                    HttpStatus.CONFLICT.value(),
                    exceeds
            );
        }

        EntryResponse entry = appendEntry(business, LedgerEntryType.REFUND, request.amount(), null, spend, now);
        return idempotencyService.saveResponse(
                business,
                idempotencyKey,
                endpoint,
                requestHash,
                HttpStatus.CREATED.value(),
                entry
        );
    }

    private Business lockBusiness(String businessId) {
        return businessRepository.findByIdForUpdate(businessId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND,
                        ErrorCode.NOT_FOUND,
                        "Resource not found"
                ));
    }

    private EntryResponse appendEntry(
            Business business,
            LedgerEntryType type,
            long amount,
            String memo,
            LedgerEntry refundOf,
            Instant createdAt
    ) {
        String businessId = business.getId();
        String day = ledgerTimeService.dayOf(createdAt);

        Optional<LedgerEntry> latest = ledgerEntryRepository
                .findLatestForBusinessAndDay(businessId, day, PageRequest.of(0, 1))
                .stream()
                .findFirst();

        int nextSeq = latest.map(e -> e.getSeq() + 1).orElse(1);
        String previousDigest = latest
                .map(LedgerEntry::getDigest)
                .orElseGet(() -> ledgerDigestService.genesisDigest(businessId, day));

        String entryId = LedgerEntry.newId();
        String digest = ledgerDigestService.entryDigest(
                previousDigest,
                entryId,
                type,
                amount,
                createdAt,
                businessId
        );

        LedgerEntry entry = new LedgerEntry(
                entryId,
                business,
                type,
                amount,
                memo,
                refundOf,
                createdAt,
                day,
                nextSeq,
                previousDigest,
                digest
        );
        LedgerEntry saved = ledgerEntryRepository.saveAndFlush(entry);
        LedgerDayCheckpoint checkpoint = checkpointRepository
                .findByBusinessIdAndDay(businessId, day)
                .orElse(null);
        if (checkpoint == null) {
            checkpoint = new LedgerDayCheckpoint(
                    businessId,
                    day,
                    nextSeq,
                    saved.getId(),
                    digest,
                    createdAt
            );
        } else {
            checkpoint.advanceTo(nextSeq, saved.getId(), digest, createdAt);
        }
        checkpointRepository.saveAndFlush(checkpoint);
        return EntryResponse.from(saved);
    }
}
