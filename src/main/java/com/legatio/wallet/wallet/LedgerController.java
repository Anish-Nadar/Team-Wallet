package com.legatio.wallet.wallet;

import com.legatio.wallet.security.CurrentTenant;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class LedgerController {

    private final LedgerAuditService ledgerAuditService;
    private final CurrentTenant currentTenant;

    public LedgerController(LedgerAuditService ledgerAuditService, CurrentTenant currentTenant) {
        this.ledgerAuditService = ledgerAuditService;
        this.currentTenant = currentTenant;
    }

    @GetMapping("/entries/{id}")
    public EntryResponse getEntry(@PathVariable("id") String entryId) {
        return ledgerAuditService.getEntry(currentTenant.requireBusinessId(), entryId);
    }

    @GetMapping("/ledger")
    public LedgerResponse getLedger(@RequestParam(value = "day", required = false) String day) {
        return ledgerAuditService.getLedger(currentTenant.requireBusinessId(), day);
    }

    @GetMapping("/ledger/verify")
    public LedgerVerifyResponse verifyLedger(@RequestParam(value = "day", required = false) String day) {
        return ledgerAuditService.verifyLedger(currentTenant.requireBusinessId(), day);
    }
}
