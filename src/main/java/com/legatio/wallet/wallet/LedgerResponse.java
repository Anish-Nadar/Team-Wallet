package com.legatio.wallet.wallet;

import java.util.List;

public record LedgerResponse(String day, List<EntryResponse> entries) {
}
