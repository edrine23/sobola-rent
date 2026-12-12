package com.sobolarent.identity.web;

import com.sobolarent.identity.application.RefreshSession;
import com.sobolarent.identity.application.RegisterMember;
import com.sobolarent.identity.application.SignIn;
import com.sobolarent.identity.application.SignOut;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Sign-up and session endpoints. All four are public (declared in {@link IdentityWebConfig}): the
 * caller has no access token yet, or it has expired. The refresh token is their proof.
 */
@RestController
@RequestMapping("/api/v1/auth")
class AuthController {

    private final RegisterMember registerMember;
    private final SignIn signIn;
    private final RefreshSession refreshSession;
    private final SignOut signOut;
    private final RefreshTokenTransport transport;

    AuthController(
            RegisterMember registerMember,
            SignIn signIn,
            RefreshSession refreshSession,
            SignOut signOut,
            RefreshTokenTransport transport) {
        this.registerMember = registerMember;
        this.signIn = signIn;
        this.refreshSession = refreshSession;
        this.signOut = signOut;
        this.transport = transport;
    }

    @PostMapping("/register")
    ResponseEntity<SessionResponse> register(
            @Valid @RequestBody RegisterRequest body, HttpServletRequest request, HttpServletResponse response) {
        SessionResponse session = transport.respond(registerMember.handle(body.toCommand()), request, response);
        return ResponseEntity.created(URI.create("/api/v1/me")).body(session);
    }

    @PostMapping("/login")
    SessionResponse login(
            @Valid @RequestBody LoginRequest body, HttpServletRequest request, HttpServletResponse response) {
        return transport.respond(
                signIn.handle(new SignIn.Command(body.identifier(), body.password())), request, response);
    }

    @PostMapping("/refresh")
    SessionResponse refresh(
            @Valid @RequestBody(required = false) RefreshRequest body,
            HttpServletRequest request,
            HttpServletResponse response) {
        return transport.respond(refreshSession.handle(transport.presentedToken(body, request)), request, response);
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(
            @Valid @RequestBody(required = false) RefreshRequest body,
            HttpServletRequest request,
            HttpServletResponse response) {
        signOut.handle(transport.presentedToken(body, request));
        if (transport.isWeb(request)) {
            transport.clearCookie(response);
        }
    }
}
