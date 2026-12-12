package com.sobolarent.identity.web;

import com.sobolarent.identity.application.EndMySession;
import com.sobolarent.identity.application.ListMySessions;
import com.sobolarent.identity.application.LogOutEverywhere;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The signed-in user's own devices. Any signed-in user; no special permission. */
@Tag(name = "Sessions", description = "The devices I am signed in on.")
@RestController
@RequestMapping("/api/v1/me/sessions")
class MeSessionsController {

    private final ListMySessions listMySessions;
    private final EndMySession endMySession;
    private final LogOutEverywhere logOutEverywhere;
    private final RefreshTokenTransport transport;

    MeSessionsController(
            ListMySessions listMySessions,
            EndMySession endMySession,
            LogOutEverywhere logOutEverywhere,
            RefreshTokenTransport transport) {
        this.listMySessions = listMySessions;
        this.endMySession = endMySession;
        this.logOutEverywhere = logOutEverywhere;
        this.transport = transport;
    }

    @Operation(
            summary = "My signed-in devices",
            description = "Most recently used first. At most 10: signing in on an 11th signs out the least recently "
                    + "used.")
    @ApiResponse(responseCode = "200", description = "My live sessions.")
    @GetMapping
    @PreAuthorize("isAuthenticated()")
    List<SessionInfoResponse> list() {
        return listMySessions.handle().stream().map(SessionInfoResponse::of).toList();
    }

    /** Sign out one device ("my old phone"). */
    @Operation(summary = "Sign out one device", description = "Its access token still works for at most 15 minutes.")
    @ApiResponse(responseCode = "204", description = "Signed out.")
    @ApiResponse(responseCode = "404", description = "`SESSION_NOT_FOUND`: not one of my live sessions.")
    @DeleteMapping("/{sessionId}")
    @PreAuthorize("isAuthenticated()")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void end(@PathVariable UUID sessionId) {
        endMySession.handle(sessionId);
    }

    /** Log out everywhere, this device included. */
    @Operation(
            summary = "Log out everywhere",
            description = "Every session ends, this one included, and live access tokens stop working. Sign in "
                    + "again afterwards.")
    @ApiResponse(responseCode = "204", description = "Logged out everywhere.")
    @DeleteMapping
    @PreAuthorize("isAuthenticated()")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void endAll(HttpServletRequest request, HttpServletResponse response) {
        logOutEverywhere.handle();
        if (transport.isWeb(request)) {
            transport.clearCookie(response);
        }
    }
}
