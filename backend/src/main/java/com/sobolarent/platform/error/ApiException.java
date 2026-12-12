package com.sobolarent.platform.error;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import org.springframework.http.HttpStatus;

/**
 * Every error the API returns on purpose. Use cases throw one of the nested types, for example
 * {@code throw new ApiException.NotFound(PropertyErrorCode.PROPERTY_NOT_FOUND, "No such property")};
 * {@link GlobalExceptionHandler} turns it into an RFC 9457 problem response with the code.
 *
 * <p>The message becomes the problem's {@code detail}. Write it for a developer reading the
 * response, and never put personal data, secrets or SQL in it.
 */
public abstract sealed class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final ErrorCode errorCode;

    private ApiException(HttpStatus status, ErrorCode errorCode, String message) {
        super(message);
        this.status = Objects.requireNonNull(status, "status");
        this.errorCode = Objects.requireNonNull(errorCode, "errorCode");
    }

    public HttpStatus status() {
        return status;
    }

    public ErrorCode errorCode() {
        return errorCode;
    }

    /** 400: the request is malformed or uses unsupported parameters. */
    public static final class BadRequest extends ApiException {
        public BadRequest(ErrorCode errorCode, String message) {
            super(HttpStatus.BAD_REQUEST, errorCode, message);
        }
    }

    /** 401: the caller is not signed in, or the credentials are wrong. */
    public static final class Unauthenticated extends ApiException {
        public Unauthenticated(ErrorCode errorCode, String message) {
            super(HttpStatus.UNAUTHORIZED, errorCode, message);
        }
    }

    /** 403: signed in, but not allowed to do this. */
    public static final class Forbidden extends ApiException {
        public Forbidden(ErrorCode errorCode, String message) {
            super(HttpStatus.FORBIDDEN, errorCode, message);
        }
    }

    /** 404: the resource does not exist, or this caller must not learn that it does. */
    public static final class NotFound extends ApiException {
        public NotFound(ErrorCode errorCode, String message) {
            super(HttpStatus.NOT_FOUND, errorCode, message);
        }
    }

    /** 409: the request clashes with the current state (a duplicate, a concurrent change). */
    public static final class Conflict extends ApiException {
        public Conflict(ErrorCode errorCode, String message) {
            super(HttpStatus.CONFLICT, errorCode, message);
        }
    }

    /** 413: the request body is bigger than allowed. */
    public static final class PayloadTooLarge extends ApiException {
        public PayloadTooLarge(ErrorCode errorCode, String message) {
            super(HttpStatus.CONTENT_TOO_LARGE, errorCode, message);
        }
    }

    /** 415: the body is of a type this endpoint does not accept. */
    public static final class UnsupportedMediaType extends ApiException {
        public UnsupportedMediaType(ErrorCode errorCode, String message) {
            super(HttpStatus.UNSUPPORTED_MEDIA_TYPE, errorCode, message);
        }
    }

    /** 422: a well-formed request that breaks a business rule. */
    public static final class BusinessRuleViolation extends ApiException {
        public BusinessRuleViolation(ErrorCode errorCode, String message) {
            super(HttpStatus.UNPROCESSABLE_CONTENT, errorCode, message);
        }
    }

    /**
     * 429: too many requests. The wait, when known, is sent as the standard {@code Retry-After}
     * header (whole seconds, rounded up) so clients can back off exactly.
     */
    public static final class RateLimited extends ApiException {
        private final Duration retryAfter;

        public RateLimited(ErrorCode errorCode, String message, Duration retryAfter) {
            super(HttpStatus.TOO_MANY_REQUESTS, errorCode, message);
            this.retryAfter = retryAfter;
        }

        public Optional<Duration> retryAfter() {
            return Optional.ofNullable(retryAfter);
        }

        /** Whole seconds, rounded up, never less than 1. */
        public static long toRetryAfterSeconds(Duration wait) {
            long seconds = wait.toSeconds() + (wait.toNanosPart() > 0 ? 1 : 0);
            return Math.max(1, seconds);
        }
    }

    /** 503: a dependency (storage, a provider) is down; retrying later can work. */
    public static final class ServiceUnavailable extends ApiException {
        public ServiceUnavailable(ErrorCode errorCode, String message) {
            super(HttpStatus.SERVICE_UNAVAILABLE, errorCode, message);
        }
    }
}
