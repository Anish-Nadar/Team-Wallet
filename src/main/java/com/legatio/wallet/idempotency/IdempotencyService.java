package com.legatio.wallet.idempotency;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.legatio.wallet.business.Business;
import com.legatio.wallet.common.error.ApiException;
import com.legatio.wallet.common.error.ErrorCode;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

@Service
public class IdempotencyService {

    public static final String HEADER_NAME = "Idempotency-Key";
    public static final int MAX_KEY_LENGTH = 64;

    private final IdempotencyRecordRepository idempotencyRecordRepository;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public IdempotencyService(
            IdempotencyRecordRepository idempotencyRecordRepository,
            ObjectMapper objectMapper,
            Clock clock
    ) {
        this.idempotencyRecordRepository = idempotencyRecordRepository;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public String validateKey(String rawKey) {
        if (rawKey == null) {
            throw invalidKey("Idempotency-Key header is required");
        }
        String trimmed = rawKey.trim();
        if (trimmed.isEmpty() || trimmed.length() > MAX_KEY_LENGTH) {
            throw invalidKey("Idempotency-Key header must be between 1 and 64 characters");
        }
        for (int i = 0; i < trimmed.length(); i++) {
            char ch = trimmed.charAt(i);
            if (ch < 0x20 || ch == 0x7F) {
                throw invalidKey("Idempotency-Key header contains invalid characters");
            }
        }
        return trimmed;
    }

    public Optional<IdempotencyResult> findReplayOrThrowMismatch(
            String businessId,
            String idempotencyKey,
            String requestHash
    ) {
        return idempotencyRecordRepository
                .findByBusinessIdAndIdempotencyKey(businessId, idempotencyKey)
                .map(record -> {
                    if (!record.getRequestHash().equals(requestHash)) {
                        throw new ApiException(
                                HttpStatus.UNPROCESSABLE_ENTITY,
                                ErrorCode.IDEMPOTENCY_MISMATCH,
                                "Idempotency-Key was already used with a different request"
                        );
                    }
                    if (record.getResponseStatus() == null || record.getResponseBody() == null) {
                        throw new IllegalStateException(
                                "Incomplete idempotency record for business " + businessId
                        );
                    }
                    return new IdempotencyResult(
                            record.getResponseStatus(),
                            parseBody(record.getResponseBody())
                    );
                });
    }

    public IdempotencyResult saveResponse(
            Business business,
            String idempotencyKey,
            String endpoint,
            String requestHash,
            int status,
            Object responsePayload
    ) {
        String json = serializeBody(responsePayload);
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        IdempotencyRecord record = new IdempotencyRecord(
                business,
                idempotencyKey,
                endpoint,
                requestHash,
                status,
                json,
                now
        );
        idempotencyRecordRepository.saveAndFlush(record);
        return new IdempotencyResult(status, parseBody(json));
    }

    private ApiException invalidKey(String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, detail);
    }

    private String serializeBody(Object payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize idempotent response body", ex);
        }
    }

    private JsonNode parseBody(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to parse stored idempotent response body", ex);
        }
    }
}
