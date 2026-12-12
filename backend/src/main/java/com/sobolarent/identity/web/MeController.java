package com.sobolarent.identity.web;

import com.sobolarent.identity.application.ChangePassword;
import com.sobolarent.identity.application.GetMyProfile;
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

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    MeResponse me() {
        return MeResponse.of(getMyProfile.handle());
    }

    /** Answers a NEW session: every other session ends. Clients replace their stored tokens. */
    @PostMapping("/password")
    @PreAuthorize("isAuthenticated()")
    SessionResponse changePassword(
            @Valid @RequestBody ChangePasswordRequest body, HttpServletRequest request, HttpServletResponse response) {
        return transport.respond(changePassword.handle(body.toCommand()), request, response);
    }
}
