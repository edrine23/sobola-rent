package com.sobolarent.identity.web;

import com.sobolarent.identity.application.IdentityErrorCode;
import com.sobolarent.identity.application.Session;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.time.BusinessClock;
import com.sobolarent.platform.web.ClientPlatform;
import com.sobolarent.platform.web.CorsProperties;
import com.sobolarent.platform.web.RequestIdFilter;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Optional;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/**
 * Where the refresh token travels:
 *
 * <ul>
 *   <li><b>Web</b> ({@code X-Client-Platform: WEB}): an HttpOnly cookie. Page JavaScript can never
 *       read it, so a script-injection bug cannot steal it. Browsers attach cookies by themselves,
 *       so cookie calls also need CSRF defence: {@code SameSite=Strict}, a path limited to the auth
 *       endpoints, and an Origin check against our own web app.
 *   <li><b>Mobile</b> (anything else): the response body. Apps keep it in the Android Keystore or
 *       iOS Keychain and send it back in the body; no cookies, so no CSRF.
 * </ul>
 */
@Component
class RefreshTokenTransport {

    /** The {@code __Secure-} prefix: browsers refuse the cookie unless it is also Secure. */
    static final String COOKIE_NAME = "__Secure-sobola_rt";

    static final String COOKIE_PATH = "/api/v1/auth";

    private final CorsProperties cors;
    private final BusinessClock clock;

    RefreshTokenTransport(CorsProperties cors, BusinessClock clock) {
        this.cors = cors;
        this.clock = clock;
    }

    /** Web gets the refresh token as the cookie (never in the body), mobile gets it in the body. */
    SessionResponse respond(Session session, HttpServletRequest request, HttpServletResponse response) {
        boolean web = isWeb(request);
        if (web) {
            writeCookie(response, session.refreshToken(), session.refreshTokenExpiresAt());
        }
        return SessionResponse.of(session, !web);
    }

    /** The presented refresh token: the cookie for the web app (after the Origin check), else the body. */
    String presentedToken(RefreshRequest body, HttpServletRequest request) {
        if (isWeb(request)) {
            requireTrustedOrigin(request);
            return readCookie(request).orElse(null);
        }
        return body == null ? null : body.refreshToken();
    }

    boolean isWeb(HttpServletRequest request) {
        return ClientPlatform.fromHeader(request.getHeader(RequestIdFilter.CLIENT_PLATFORM_HEADER))
                == ClientPlatform.WEB;
    }

    void clearCookie(HttpServletResponse response) {
        response.addHeader(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO).toString());
    }

    private Optional<String> readCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        return cookies == null
                ? Optional.empty()
                : Arrays.stream(cookies)
                        .filter(cookie -> COOKIE_NAME.equals(cookie.getName()))
                        .map(Cookie::getValue)
                        .findFirst();
    }

    private void writeCookie(HttpServletResponse response, String refreshToken, Instant expiresAt) {
        Duration maxAge = Duration.between(clock.now(), expiresAt);
        response.addHeader(HttpHeaders.SET_COOKIE, cookie(refreshToken, maxAge).toString());
    }

    /** CSRF defence for cookie calls: only our own web app may make them. */
    private void requireTrustedOrigin(HttpServletRequest request) {
        String origin = request.getHeader(HttpHeaders.ORIGIN);
        if (origin == null || !cors.allowedOrigins().contains(origin)) {
            throw new ApiException.Forbidden(
                    IdentityErrorCode.ORIGIN_NOT_ALLOWED, "This request must come from the Sobola web app.");
        }
    }

    private static ResponseCookie cookie(String value, Duration maxAge) {
        return ResponseCookie.from(COOKIE_NAME, value)
                .httpOnly(true)
                .secure(true)
                .sameSite("Strict")
                .path(COOKIE_PATH)
                .maxAge(maxAge)
                .build();
    }
}
