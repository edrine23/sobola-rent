package com.sobolarent.identity.web;

import com.sobolarent.identity.application.RefreshSession;
import com.sobolarent.identity.application.RegisterMember;
import com.sobolarent.identity.application.SignIn;
import com.sobolarent.identity.application.SignOut;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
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
@Tag(name = "Auth", description = "Sign up, sign in, keep a session going, sign out. No access token needed.")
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

    @Operation(
            summary = "Sign up as a member",
            description = "Creates a MEMBER with a random Sobola ID and signs them in. Email and Ugandan phone are "
                    + "both required; the password needs 12+ characters, must not be a common password or contain "
                    + "the person's name, email or phone. `@sobolarent.com` addresses cannot sign up. Send the "
                    + "Terms of Service and Privacy Notice versions you showed (`GET /legal/{slug}/current`): "
                    + "signing up accepts them.")
    @ApiResponse(responseCode = "201", description = "Signed up and signed in. `Location: /api/v1/me`.")
    @ApiResponse(responseCode = "400", description = "`VALIDATION_FAILED`: every bad field is listed in `errors`.")
    @ApiResponse(
            responseCode = "409",
            description = "`EMAIL_ALREADY_REGISTERED`, `PHONE_ALREADY_REGISTERED`, or `LEGAL_VERSION_OUTDATED`: "
                    + "newer terms came out meanwhile; reload them, show them, send again.")
    @ApiResponse(responseCode = "422", description = "`PASSWORD_TOO_PERSONAL` or `STAFF_EMAIL_NOT_ALLOWED`.")
    @ApiResponse(
            responseCode = "429",
            description = "`RATE_LIMITED`: too many sign-ups from this address (30 an hour). See `Retry-After`.")
    @ApiResponse(
            responseCode = "503",
            description = "`LEGAL_TERMS_UNAVAILABLE`: no terms are published yet, so sign-up is not open.")
    @PostMapping("/register")
    ResponseEntity<SessionResponse> register(
            @Valid @RequestBody RegisterRequest body, HttpServletRequest request, HttpServletResponse response) {
        SessionResponse session = transport.respond(registerMember.handle(body.toCommand()), request, response);
        return ResponseEntity.created(URI.create("/api/v1/me")).body(session);
    }

    @Operation(
            summary = "Sign in",
            description = "With an email or a Ugandan phone in any spelling. A wrong password and an unknown account "
                    + "get the same answer. 5 wrong passwords in 15 minutes lock that email or phone for 15 minutes "
                    + "(doubling up to an hour), even with the right password.")
    @ApiResponse(responseCode = "200", description = "Signed in.")
    @ApiResponse(responseCode = "400", description = "`VALIDATION_FAILED`.")
    @ApiResponse(responseCode = "401", description = "`AUTH_INVALID_CREDENTIALS`.")
    @ApiResponse(
            responseCode = "403",
            description = "`ACCOUNT_SUSPENDED` or `ACCOUNT_DEACTIVATED` (only after a correct password).")
    @ApiResponse(
            responseCode = "429",
            description =
                    "`AUTH_TOO_MANY_ATTEMPTS` (locked) or `RATE_LIMITED` (30 a minute per address). See `Retry-After`.")
    @PostMapping("/login")
    SessionResponse login(
            @Valid @RequestBody LoginRequest body, HttpServletRequest request, HttpServletResponse response) {
        return transport.respond(
                signIn.handle(new SignIn.Command(body.identifier(), body.password())), request, response);
    }

    @Operation(
            summary = "Renew the access token",
            description = "Mobile: send `refreshToken` in the body. Web (`X-Client-Platform: WEB`): send no body; the "
                    + "HttpOnly cookie is used and the request must come from the web app's origin. Every refresh "
                    + "returns a NEW refresh token: store it. The old one works for 30 more seconds; used after "
                    + "that, the whole session ends.")
    @ApiResponse(responseCode = "200", description = "New tokens.")
    @ApiResponse(responseCode = "401", description = "`AUTH_REFRESH_TOKEN_INVALID`: sign in again.")
    @ApiResponse(responseCode = "403", description = "`ORIGIN_NOT_ALLOWED` (web only).")
    @ApiResponse(responseCode = "429", description = "`RATE_LIMITED`: 120 a minute per address.")
    @PostMapping("/refresh")
    SessionResponse refresh(
            @Valid @RequestBody(required = false) RefreshRequest body,
            HttpServletRequest request,
            HttpServletResponse response) {
        return transport.respond(refreshSession.handle(transport.presentedToken(body, request)), request, response);
    }

    @Operation(
            summary = "Sign out this device",
            description = "Ends this device's session. Safe to repeat. Discard the access token: it still works "
                    + "for at most 15 minutes.")
    @ApiResponse(responseCode = "204", description = "Signed out (also when the token was already unknown).")
    @ApiResponse(responseCode = "403", description = "`ORIGIN_NOT_ALLOWED` (web only).")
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
