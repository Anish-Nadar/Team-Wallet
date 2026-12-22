package com.legatio.wallet.wallet;

import com.fasterxml.jackson.databind.JsonNode;
import com.legatio.wallet.idempotency.IdempotencyResult;
import com.legatio.wallet.idempotency.IdempotencyService;
import com.legatio.wallet.security.CurrentTenant;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class WalletController {

    private final WalletService walletService;
    private final CurrentTenant currentTenant;

    public WalletController(WalletService walletService, CurrentTenant currentTenant) {
        this.walletService = walletService;
        this.currentTenant = currentTenant;
    }

    @GetMapping("/wallet")
    public WalletResponse getWallet() {
        return walletService.getBalance(currentTenant.requireBusinessId());
    }

    @PostMapping("/topups")
    public ResponseEntity<JsonNode> topUp(
            @RequestHeader(value = IdempotencyService.HEADER_NAME, required = false) String idempotencyKey,
            @RequestHeader(value = LedgerTimeService.X_CLOCK_HEADER, required = false) String xClock,
            @Valid @RequestBody TopupRequest request
    ) {
        IdempotencyResult result = walletService.topUp(
                currentTenant.requireBusinessId(),
                idempotencyKey,
                xClock,
                request
        );
        return ResponseEntity.status(result.status()).body(result.body());
    }

    @PostMapping("/spends")
    public ResponseEntity<JsonNode> spend(
            @RequestHeader(value = IdempotencyService.HEADER_NAME, required = false) String idempotencyKey,
            @RequestHeader(value = LedgerTimeService.X_CLOCK_HEADER, required = false) String xClock,
            @Valid @RequestBody SpendRequest request
    ) {
        IdempotencyResult result = walletService.spend(
                currentTenant.requireBusinessId(),
                idempotencyKey,
                xClock,
                request
        );
        return ResponseEntity.status(result.status()).body(result.body());
    }

    @PostMapping("/spends/{id}/refunds")
    public ResponseEntity<JsonNode> refund(
            @PathVariable("id") String spendId,
            @RequestHeader(value = IdempotencyService.HEADER_NAME, required = false) String idempotencyKey,
            @RequestHeader(value = LedgerTimeService.X_CLOCK_HEADER, required = false) String xClock,
            @Valid @RequestBody RefundRequest request
    ) {
        IdempotencyResult result = walletService.refund(
                currentTenant.requireBusinessId(),
                spendId,
                idempotencyKey,
                xClock,
                request
        );
        return ResponseEntity.status(result.status()).body(result.body());
    }
}
