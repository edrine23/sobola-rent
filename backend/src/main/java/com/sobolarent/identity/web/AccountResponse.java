package com.sobolarent.identity.web;

import com.sobolarent.identity.application.AccountSummary;
import java.util.List;
import java.util.UUID;

/** An account as the apps see it. {@code phone} can be null (staff without one). */
record AccountResponse(
        UUID id,
        String sobolaId,
        String firstName,
        String lastName,
        String email,
        String phone,
        boolean emailVerified,
        boolean phoneVerified,
        List<String> roles) {

    static AccountResponse of(AccountSummary account) {
        return new AccountResponse(
                account.id(),
                account.sobolaId(),
                account.firstName(),
                account.lastName(),
                account.email(),
                account.phone(),
                account.emailVerified(),
                account.phoneVerified(),
                account.roles().stream().sorted().toList());
    }
}
