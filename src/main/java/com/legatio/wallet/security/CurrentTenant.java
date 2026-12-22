package com.legatio.wallet.security;

import com.legatio.wallet.common.error.ApiException;
import com.legatio.wallet.common.error.ErrorCode;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Component
public class CurrentTenant {

    public AuthenticatedUser requireUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthenticatedUser user)) {
            throw new ApiException(
                    HttpStatus.UNAUTHORIZED,
                    ErrorCode.UNAUTHENTICATED,
                    "Authentication required"
            );
        }
        return user;
    }

    public String requireBusinessId() {
        return requireUser().businessId();
    }

    public String requireUserId() {
        return requireUser().userId();
    }
}
