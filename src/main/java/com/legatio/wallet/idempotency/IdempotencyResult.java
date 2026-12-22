package com.legatio.wallet.idempotency;

import com.fasterxml.jackson.databind.JsonNode;

public record IdempotencyResult(int status, JsonNode body) {
}
