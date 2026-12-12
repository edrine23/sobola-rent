package com.sobolarent.platform.error;

import org.slf4j.MDC;

/**
 * The id of the request being handled. {@code platform.web.RequestIdFilter} puts it in the logging
 * context (MDC) for the whole request; every log line and every problem response carries it, so a
 * user's report can be matched to the exact log lines.
 */
public final class TraceId {

    /** The MDC key, also used as {@code %X{traceId}} in log patterns. */
    public static final String MDC_KEY = "traceId";

    private TraceId() {}

    /** The current request's id, or {@code null} outside a request (a job, a test). */
    public static String current() {
        return MDC.get(MDC_KEY);
    }
}
