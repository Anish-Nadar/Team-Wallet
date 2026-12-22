package com.legatio.wallet.security;

public record AuthenticatedUser(String userId, String businessId, String email) {
}
