package com.sobolarent.identity.web;

import com.sobolarent.identity.application.AccountSummary;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;

/** An account as the apps see it. {@code phone} can be null (staff without one). */
record AccountResponse(
        UUID id,

        @Schema(example = "SBL-7K3M-9QX2", description = "Public id people can share")
        String sobolaId,

        String firstName,
        String lastName,
        String email,
        @Schema(example = "+256772123456") String phone,
        boolean emailVerified,
        boolean phoneVerified,
        @Schema(example = "[\"MEMBER\"]") List<String> roles) {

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
