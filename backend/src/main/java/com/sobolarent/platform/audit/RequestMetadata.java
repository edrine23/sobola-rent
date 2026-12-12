package com.sobolarent.platform.audit;

import com.sobolarent.platform.error.TraceId;
import com.sobolarent.platform.web.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.MDC;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Where an audited action came from. The fields are null when there is no HTTP request (jobs).
 *
 * <p>The IP is the servlet's remote address. Behind the reverse proxy, the prod profile makes
 * Tomcat take it from {@code X-Forwarded-For}, for trusted proxies only.
 */
public record RequestMetadata(
        String ipAddress, String userAgent, String clientPlatform, String appVersion, String traceId) {

    private static final int MAX_USER_AGENT = 255;

    /** The current request's metadata; every field is null outside an HTTP request. */
    public static RequestMetadata current() {
        String traceId = TraceId.current();
        String platform = MDC.get(RequestIdFilter.MDC_CLIENT_PLATFORM);
        String appVersion = MDC.get(RequestIdFilter.MDC_APP_VERSION);
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (!(attributes instanceof ServletRequestAttributes servlet)) {
            return new RequestMetadata(null, null, platform, appVersion, traceId);
        }
        HttpServletRequest request = servlet.getRequest();
        return new RequestMetadata(
                request.getRemoteAddr(),
                cleanUserAgent(request.getHeader("User-Agent")),
                platform,
                appVersion,
                traceId);
    }

    private static String cleanUserAgent(String userAgent) {
        if (userAgent == null) {
            return null;
        }
        String cleaned = userAgent.replaceAll("\\p{Cntrl}", "");
        return cleaned.length() > MAX_USER_AGENT ? cleaned.substring(0, MAX_USER_AGENT) : cleaned;
    }
}
