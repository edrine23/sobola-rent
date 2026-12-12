package com.sobolarent.platform.error;

import jakarta.validation.ConstraintViolationException;
import java.sql.SQLException;
import java.util.Comparator;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * The single place that turns every failure into an RFC 9457 problem response:
 *
 * <pre>
 * { "type": "about:blank", "title": "Not Found", "status": 404, "detail": "...",
 *   "instance": "/api/v1/...", "code": "NOT_FOUND", "traceId": "..." }
 * </pre>
 *
 * <p>Framework errors (unreadable JSON, wrong method, wrong media type, unknown path) are produced
 * by the Spring base class and get a {@code code} and {@code traceId} here. Our own {@link
 * ApiException} family and the security and database exceptions are mapped explicitly. Anything
 * unexpected becomes a logged 500 that reveals nothing about the cause.
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    /** Postgres SQLSTATE codes that mean "the data clashes", not "our code is wrong". */
    static final String UNIQUE_VIOLATION = "23505";

    static final String FOREIGN_KEY_VIOLATION = "23503";

    // ----- our own exceptions -----

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ProblemDetail> handleApiException(ApiException ex) {
        log.debug("API exception [{}]: {}", ex.errorCode().code(), ex.getMessage());
        ResponseEntity.BodyBuilder builder = builder(ex.status());
        if (ex instanceof ApiException.RateLimited limited) {
            limited.retryAfter()
                    .ifPresent(wait -> builder.header(
                            HttpHeaders.RETRY_AFTER,
                            Long.toString(ApiException.RateLimited.toRetryAfterSeconds(wait))));
        }
        return builder.body(problem(ex.status(), ex.errorCode(), ex.getMessage()));
    }

    // ----- security -----

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ProblemDetail> handleAccessDenied(AccessDeniedException ex) {
        if (isAnonymous()) {
            // Method security throws AccessDeniedException for anonymous callers too. They should
            // see 401 (sign in), not 403 (signed in but not allowed).
            return respond(
                    HttpStatus.UNAUTHORIZED,
                    CommonErrorCode.UNAUTHENTICATED,
                    "Authentication is required to access this resource.");
        }
        log.debug("Access denied: {}", ex.getMessage());
        return respond(
                HttpStatus.FORBIDDEN, CommonErrorCode.FORBIDDEN, "You do not have permission to perform this action.");
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ProblemDetail> handleAuthentication(AuthenticationException ex) {
        log.debug("Authentication failure: {}", ex.getClass().getSimpleName());
        return respond(
                HttpStatus.UNAUTHORIZED,
                CommonErrorCode.UNAUTHENTICATED,
                "Authentication is required to access this resource.");
    }

    // ----- database -----

    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ResponseEntity<ProblemDetail> handleOptimisticLock(ObjectOptimisticLockingFailureException ex) {
        log.debug("Optimistic lock conflict: {}", ex.getMessage());
        return respond(
                HttpStatus.CONFLICT,
                CommonErrorCode.CONCURRENT_UPDATE,
                "This record was just changed by another request. Reload it and try again.");
    }

    /**
     * A duplicate value, or a reference to or from a row that is gone, is a real conflict (409).
     * Any other integrity failure (NOT NULL, CHECK, a value too long) means validation missed
     * something: that is our bug, so it is a logged 500, not an excuse handed to the client.
     * Constraint names and SQL stay in the logs either way.
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ProblemDetail> handleDataIntegrity(DataIntegrityViolationException ex) {
        String sqlState = sqlState(ex);
        if (UNIQUE_VIOLATION.equals(sqlState) || FOREIGN_KEY_VIOLATION.equals(sqlState)) {
            log.warn(
                    "Data conflict [{}]: {}",
                    sqlState,
                    ex.getMostSpecificCause().getMessage());
            return respond(
                    HttpStatus.CONFLICT, CommonErrorCode.DATA_CONFLICT, "The request conflicts with existing data.");
        }
        log.error("Data integrity violation [sqlState={}]", sqlState, ex);
        return respond(
                HttpStatus.INTERNAL_SERVER_ERROR, CommonErrorCode.INTERNAL_ERROR, "An unexpected error occurred.");
    }

    // ----- validation -----

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ProblemDetail> handleConstraintViolation(ConstraintViolationException ex) {
        List<FieldViolation> violations = ex.getConstraintViolations().stream()
                .map(v -> new FieldViolation(lastNode(v.getPropertyPath().toString()), v.getMessage()))
                .sorted(Comparator.comparing(FieldViolation::field))
                .toList();
        ProblemDetail problem = problem(
                HttpStatus.BAD_REQUEST, CommonErrorCode.VALIDATION_FAILED, "Validation failed for one or more fields.");
        problem.setProperty("errors", violations);
        return builder(HttpStatus.BAD_REQUEST).body(problem);
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<FieldViolation> violations = ex.getBindingResult().getAllErrors().stream()
                .map(error -> new FieldViolation(
                        error instanceof FieldError fieldError ? fieldError.getField() : error.getObjectName(),
                        error.getDefaultMessage()))
                .sorted(Comparator.comparing(FieldViolation::field))
                .toList();
        ProblemDetail problem = problem(
                HttpStatus.BAD_REQUEST, CommonErrorCode.VALIDATION_FAILED, "Validation failed for one or more fields.");
        problem.setProperty("errors", violations);
        return handleExceptionInternal(ex, problem, headers, HttpStatus.BAD_REQUEST, request);
    }

    // ----- add code and traceId to everything the Spring base class produces -----

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception ex, Object body, HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {
        ResponseEntity<Object> response = super.handleExceptionInternal(ex, body, headers, statusCode, request);
        if (response != null && response.getBody() instanceof ProblemDetail problem) {
            boolean hasCode =
                    problem.getProperties() != null && problem.getProperties().containsKey("code");
            if (!hasCode) {
                decorate(problem, defaultCodeFor(statusCode));
            }
        }
        return response;
    }

    // ----- everything else -----

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleUnexpected(Exception ex) {
        log.error("Unhandled exception", ex);
        return respond(
                HttpStatus.INTERNAL_SERVER_ERROR, CommonErrorCode.INTERNAL_ERROR, "An unexpected error occurred.");
    }

    // ----- helpers -----

    private static ResponseEntity<ProblemDetail> respond(HttpStatus status, ErrorCode code, String detail) {
        return builder(status).body(problem(status, code, detail));
    }

    private static ResponseEntity.BodyBuilder builder(HttpStatus status) {
        ResponseEntity.BodyBuilder builder =
                ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON);
        if (status == HttpStatus.UNAUTHORIZED) {
            builder.header(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        }
        return builder;
    }

    private static ProblemDetail problem(HttpStatus status, ErrorCode code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(status.getReasonPhrase());
        decorate(problem, code);
        return problem;
    }

    private static void decorate(ProblemDetail problem, ErrorCode code) {
        problem.setProperty("code", code.code());
        String traceId = TraceId.current();
        if (traceId != null) {
            problem.setProperty("traceId", traceId);
        }
    }

    static ErrorCode defaultCodeFor(HttpStatusCode status) {
        return switch (status.value()) {
            case 401 -> CommonErrorCode.UNAUTHENTICATED;
            case 403 -> CommonErrorCode.FORBIDDEN;
            case 404 -> CommonErrorCode.NOT_FOUND;
            case 405 -> CommonErrorCode.METHOD_NOT_ALLOWED;
            case 406 -> CommonErrorCode.NOT_ACCEPTABLE;
            case 409 -> CommonErrorCode.CONFLICT;
            case 413 -> CommonErrorCode.PAYLOAD_TOO_LARGE;
            case 415 -> CommonErrorCode.UNSUPPORTED_MEDIA_TYPE;
            case 429 -> CommonErrorCode.RATE_LIMITED;
            case 503 -> CommonErrorCode.SERVICE_UNAVAILABLE;
            default -> status.is5xxServerError() ? CommonErrorCode.INTERNAL_ERROR : CommonErrorCode.REQUEST_INVALID;
        };
    }

    private static String sqlState(Throwable ex) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && sql.getSQLState() != null) {
                return sql.getSQLState();
            }
        }
        return null;
    }

    private static boolean isAnonymous() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication == null || authentication instanceof AnonymousAuthenticationToken;
    }

    private static String lastNode(String propertyPath) {
        int dot = propertyPath.lastIndexOf('.');
        return dot >= 0 ? propertyPath.substring(dot + 1) : propertyPath;
    }
}
