package com.sobolarent.identity.web;

import com.sobolarent.identity.application.EndMySession;
import com.sobolarent.identity.application.ListMySessions;
import com.sobolarent.identity.application.LogOutEverywhere;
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

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    List<SessionInfoResponse> list() {
        return listMySessions.handle().stream().map(SessionInfoResponse::of).toList();
    }

    /** Sign out one device ("my old phone"). */
    @DeleteMapping("/{sessionId}")
    @PreAuthorize("isAuthenticated()")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void end(@PathVariable UUID sessionId) {
        endMySession.handle(sessionId);
    }

    /** Log out everywhere, this device included. */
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
