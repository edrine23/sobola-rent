package com.sobolarent.platform.ratelimit;

import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.error.CommonErrorCode;
import com.sobolarent.platform.settings.Settings;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.server.PathContainer;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.util.pattern.PathPattern;

/**
 * Applies every matching {@link RateLimitPolicy} per client IP, before security and before any
 * expensive work (a refused login never reaches password hashing). A refusal is the usual problem
 * response: 429 {@code RATE_LIMITED} with {@code Retry-After}.
 *
 * <p>The client IP is the servlet's remote address. Behind Caddy, the prod profile makes Tomcat
 * take it from {@code X-Forwarded-For}, trusting only private-network proxies, so a header sent
 * from the internet cannot fake it.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10) // right after RequestIdFilter, so refusals carry a traceId
class RateLimitFilter extends OncePerRequestFilter {

    private final List<CompiledPolicy> policies;
    private final RateLimiter limiter;
    private final Settings settings;
    private final HandlerExceptionResolver resolver;

    RateLimitFilter(
            ObjectProvider<RateLimitPolicy> policies,
            RateLimiter limiter,
            Settings settings,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver) {
        this.policies = policies.orderedStream()
                .map(policy -> new CompiledPolicy(policy, policy.parsedPattern()))
                .toList();
        this.limiter = limiter;
        this.settings = settings;
        this.resolver = resolver;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return policies.isEmpty();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        PathContainer path = PathContainer.parsePath(
                request.getRequestURI().substring(request.getContextPath().length()));
        for (CompiledPolicy compiled : policies) {
            RateLimitPolicy policy = compiled.policy();
            if (!policy.method().matches(request.getMethod())
                    || !compiled.pattern().matches(path)) {
                continue;
            }
            RateLimiter.Decision decision = limiter.tryAcquire(
                    policy.name() + ":" + request.getRemoteAddr(), settings.get(policy.limit()), policy.period());
            if (!decision.allowed()) {
                resolver.resolveException(
                        request,
                        response,
                        null,
                        new ApiException.RateLimited(
                                CommonErrorCode.RATE_LIMITED,
                                "Too many requests. Please wait and try again.",
                                decision.retryAfter()));
                return;
            }
        }
        chain.doFilter(request, response);
    }

    private record CompiledPolicy(RateLimitPolicy policy, PathPattern pattern) {}
}
