package com.sobolarent.identity.web;

import com.sobolarent.identity.application.MyProfile;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;

record MeResponse(
        UUID id,
        String sobolaId,
        String firstName,
        String lastName,
        String email,
        String phone,
        boolean emailVerified,
        boolean phoneVerified,
        List<String> roles,
        List<String> permissions,
        boolean mustChangePassword,

        @Schema(description = "Links to my profile photo; null when I have none")
        PhotoResponse photo) {

    static MeResponse of(MyProfile profile) {
        AccountResponse account = AccountResponse.of(profile.account());
        return new MeResponse(
                account.id(),
                account.sobolaId(),
                account.firstName(),
                account.lastName(),
                account.email(),
                account.phone(),
                account.emailVerified(),
                account.phoneVerified(),
                account.roles(),
                profile.permissions().stream().sorted().toList(),
                profile.mustChangePassword(),
                PhotoResponse.of(profile.photo()));
    }
}
