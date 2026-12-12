package com.sobolarent.platform.web;

import com.sobolarent.platform.error.TraceId;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Runs first on every request, before security. It:
 *
 * <ul>
 *   <li>accepts a well-formed {@code X-Request-Id} from the caller, or generates one;
 *   <li>puts it in the logging context as {@code traceId} (see {@link TraceId}) and echoes it in the
 *       response header;
 *   <li>records the client platform and app version, because mobile apps cannot be force-updated
 *       at once and we need to see which versions are still calling.
 * </ul>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdFilter extends OncePerRequestFilter {

    public static final String REQUEST_ID_HEADER = "X-Request-Id";
    public static final String CLIENT_PLATFORM_HEADER = "X-Client-Platform";
    public static final String APP_VERSION_HEADER = "X-App-Version";
    public static final String MDC_CLIENT_PLATFORM = "clientPlatform";
    public static final String MDC_APP_VERSION = "appVersion";

    /** Strict on purpose: the value ends up in logs, so nothing that could forge a log line. */
    private static final Pattern VALID_REQUEST_ID = Pattern.compile("[A-Za-z0-9._-]{8,64}");

    private static final Pattern VALID_APP_VERSION = Pattern.compile("[0-9A-Za-z.+-]{1,30}");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String requestId = request.getHeader(REQUEST_ID_HEADER);
        if (requestId == null || !VALID_REQUEST_ID.matcher(requestId).matches()) {
            requestId = UUID.randomUUID().toString();
        }
        ClientPlatform platform = ClientPlatform.fromHeader(request.getHeader(CLIENT_PLATFORM_HEADER));
        String appVersion = request.getHeader(APP_VERSION_HEADER);

        response.setHeader(REQUEST_ID_HEADER, requestId);
        MDC.put(TraceId.MDC_KEY, requestId);
        MDC.put(MDC_CLIENT_PLATFORM, platform.name());
        if (appVersion != null && VALID_APP_VERSION.matcher(appVersion).matches()) {
            MDC.put(MDC_APP_VERSION, appVersion);
        }
        try {
            chain.doFilter(request, response);
        } finally {
            MDC.remove(TraceId.MDC_KEY);
            MDC.remove(MDC_CLIENT_PLATFORM);
            MDC.remove(MDC_APP_VERSION);
        }
    }
}
