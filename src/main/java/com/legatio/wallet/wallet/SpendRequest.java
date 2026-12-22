package com.legatio.wallet.wallet;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record SpendRequest(
        @NotNull(message = "must not be null")
        @Min(value = WalletConstants.MIN_AMOUNT_PAISE, message = "must be between 1 and 10000000")
        @Max(value = WalletConstants.MAX_AMOUNT_PAISE, message = "must be between 1 and 10000000")
        @JsonDeserialize(using = StrictPaiseDeserializer.class)
        Long amount,

        @Size(max = WalletConstants.MAX_MEMO_LENGTH, message = "must be at most 140 characters")
        String memo
) {
}
