package com.sobolarent.platform.error;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.sobolarent.platform.web.PageRequests;
import com.sobolarent.platform.web.RequestIdFilter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The error contract: every failure is an RFC 9457 problem with the right status, a stable {@code
 * code} and the request's {@code traceId}. Runs the real handler and request-id filter against a
 * small test controller, without a database.
 */
class ErrorContractTest {

    private static final String TRACE = "trace-1234567890";

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new FailingController())
            .setControllerAdvice(new GlobalExceptionHandler())
            .addFilters(new RequestIdFilter())
            .build();

    enum TestErrorCode implements ErrorCode {
        THING_BROKEN;

        @Override
        public String code() {
            return name();
        }
    }

    static Stream<Arguments> apiExceptions() {
        return Stream.of(
                Arguments.of("bad-request", 400, "THING_BROKEN"),
                Arguments.of("unauthenticated", 401, "THING_BROKEN"),
                Arguments.of("forbidden", 403, "THING_BROKEN"),
                Arguments.of("not-found", 404, "THING_BROKEN"),
                Arguments.of("conflict", 409, "THING_BROKEN"),
                Arguments.of("too-large", 413, "THING_BROKEN"),
                Arguments.of("media-type", 415, "THING_BROKEN"),
                Arguments.of("business-rule", 422, "THING_BROKEN"),
                Arguments.of("rate-limited", 429, "THING_BROKEN"),
                Arguments.of("unavailable", 503, "THING_BROKEN"),
                Arguments.of("unique", 409, "DATA_CONFLICT"),
                Arguments.of("foreign-key", 409, "DATA_CONFLICT"),
                Arguments.of("not-null", 500, "INTERNAL_ERROR"),
                Arguments.of("optimistic-lock", 409, "CONCURRENT_UPDATE"),
                Arguments.of("access-denied", 401, "UNAUTHENTICATED"),
                Arguments.of("bad-sort", 400, "REQUEST_INVALID"),
                Arguments.of("boom", 500, "INTERNAL_ERROR"));
    }

    @ParameterizedTest(name = "{0} -> {1} {2}")
    @MethodSource("apiExceptions")
    void eachFailureMapsToItsStatusCodeAndTraceId(String failure, int expectedStatus, String expectedCode)
            throws Exception {
        mvc.perform(get("/fail/{failure}", failure).header(RequestIdFilter.REQUEST_ID_HEADER, TRACE))
                .andExpect(status().is(expectedStatus))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(expectedStatus))
                .andExpect(jsonPath("$.code").value(expectedCode))
                .andExpect(jsonPath("$.traceId").value(TRACE))
                .andExpect(header().string(RequestIdFilter.REQUEST_ID_HEADER, TRACE));
    }

    @Test
    void unexpectedErrorsRevealNothing() throws Exception {
        mvc.perform(get("/fail/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.detail").value("An unexpected error occurred."));
    }

    @Test
    void databaseConflictsHideTheSql() throws Exception {
        mvc.perform(get("/fail/unique"))
                .andExpect(jsonPath("$.detail").value("The request conflicts with existing data."));
    }

    @Test
    void rateLimitedSaysHowLongToWait() throws Exception {
        mvc.perform(get("/fail/rate-limited"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "3"));
    }

    @Test
    void unauthenticatedAsksForABearerToken() throws Exception {
        mvc.perform(get("/fail/unauthenticated")).andExpect(header().string("WWW-Authenticate", "Bearer"));
    }

    @Test
    void invalidBodiesListEachField() throws Exception {
        mvc.perform(post("/fail/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("name"))
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }

    @Test
    void frameworkErrorsGetACodeToo() throws Exception {
        mvc.perform(post("/fail/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("REQUEST_INVALID"));
        mvc.perform(post("/fail/boom"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
    }

    @Test
    void aMissingOrMalformedRequestIdIsReplacedWithAFreshOne() throws Exception {
        mvc.perform(get("/fail/not-found").header(RequestIdFilter.REQUEST_ID_HEADER, "bad id\nforged-log-line"))
                .andExpect(header().string(
                                RequestIdFilter.REQUEST_ID_HEADER,
                                org.hamcrest.Matchers.matchesPattern(
                                        "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")));
    }

    record NamedRequest(@NotBlank String name) {}

    @RestController
    static class FailingController {

        @GetMapping("/fail/{failure}")
        void fail(@PathVariable String failure, @RequestParam(required = false) String sort) {
            TestErrorCode code = TestErrorCode.THING_BROKEN;
            switch (failure) {
                case "bad-request" -> throw new ApiException.BadRequest(code, "bad");
                case "unauthenticated" -> throw new ApiException.Unauthenticated(code, "who are you");
                case "forbidden" -> throw new ApiException.Forbidden(code, "no");
                case "not-found" -> throw new ApiException.NotFound(code, "gone");
                case "conflict" -> throw new ApiException.Conflict(code, "clash");
                case "too-large" -> throw new ApiException.PayloadTooLarge(code, "big");
                case "media-type" -> throw new ApiException.UnsupportedMediaType(code, "type");
                case "business-rule" -> throw new ApiException.BusinessRuleViolation(code, "rule");
                case "rate-limited" -> throw new ApiException.RateLimited(code, "slow down", Duration.ofMillis(2_100));
                case "unavailable" -> throw new ApiException.ServiceUnavailable(code, "down");
                case "unique" -> throw integrity("23505");
                case "foreign-key" -> throw integrity("23503");
                case "not-null" -> throw integrity("23502");
                case "optimistic-lock" -> throw new ObjectOptimisticLockingFailureException(Object.class, "id");
                case "access-denied" -> throw new AccessDeniedException("denied");
                case "bad-sort" -> PageRequests.of(0, 20, "password", Set.of("createdAt"), "createdAt");
                default -> throw new IllegalStateException("secret internals: SELECT * FROM users");
            }
        }

        @PostMapping("/fail/validate")
        void validate(@Valid @RequestBody NamedRequest request) {}

        private static DataIntegrityViolationException integrity(String sqlState) {
            return new DataIntegrityViolationException(
                    "constraint users_email_key", new SQLException("duplicate key value", sqlState));
        }
    }
}
