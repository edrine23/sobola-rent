package com.sobolarent.identity.web;

import com.sobolarent.identity.application.ChangePassword;
import com.sobolarent.identity.application.GetMyProfile;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The signed-in user's own account. Any signed-in user; no special permission. */
@Tag(name = "Me", description = "The signed-in person's own account.")
@RestController
@RequestMapping("/api/v1/me")
class MeController {

    private final GetMyProfile getMyProfile;
    private final ChangePassword changePassword;
    private final RefreshTokenTransport transport;

    MeController(GetMyProfile getMyProfile, ChangePassword changePassword, RefreshTokenTransport transport) {
        this.getMyProfile = getMyProfile;
        this.changePassword = changePassword;
        this.transport = transport;
    }

    @Operation(
            summary = "My profile",
            description = "Roles, permissions and whether a password change is required first. While "
                    + "`mustChangePassword` is true, every other endpoint answers 403 `PASSWORD_CHANGE_REQUIRED`.")
    @ApiResponse(responseCode = "200", description = "My profile.")
    @GetMapping
    @PreAuthorize("isAuthenticated()")
    MeResponse me() {
        return MeResponse.of(getMyProfile.handle());
    }

    /** Answers a NEW session: every other session ends. Clients replace their stored tokens. */
    @Operation(
            summary = "Change my password",
            description = "Needs the current password. Every session ends, live access tokens included, and this "
                    + "device gets a NEW session in the answer: replace the stored tokens. Wrong current passwords "
                    + "are limited like sign-in.")
    @ApiResponse(responseCode = "200", description = "Changed; a new session for this device.")
    @ApiResponse(responseCode = "400", description = "`VALIDATION_FAILED`: the new password breaks the policy.")
    @ApiResponse(
            responseCode = "422",
            description = "`CURRENT_PASSWORD_INCORRECT`, `PASSWORD_REUSED` or `PASSWORD_TOO_PERSONAL`.")
    @ApiResponse(
            responseCode = "429",
            description = "`AUTH_TOO_MANY_ATTEMPTS`: too many wrong current passwords. See `Retry-After`.")
    @PostMapping("/password")
    @PreAuthorize("isAuthenticated()")
    SessionResponse changePassword(
            @Valid @RequestBody ChangePasswordRequest body, HttpServletRequest request, HttpServletResponse response) {
        return transport.respond(changePassword.handle(body.toCommand()), request, response);
    }
}
