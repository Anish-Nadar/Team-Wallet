package com.legatio.wallet.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.Locale;

public record SignupRequest(
        @NotBlank(message = "must not be blank")
        @Size(max = 200, message = "must be at most 200 characters")
        String businessName,

        @NotBlank(message = "must not be blank")
        @Email(message = "must be a valid email address")
        @Size(max = 254, message = "must be at most 254 characters")
        String email,

        @NotBlank(message = "must be at least 8 characters")
        @Size(min = 8, message = "must be at least 8 characters")
        String password
) {
    public SignupRequest {
        businessName = businessName == null ? null : businessName.trim();
        email = email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }
}
