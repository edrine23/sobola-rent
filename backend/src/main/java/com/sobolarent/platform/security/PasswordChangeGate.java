package com.sobolarent.platform.security;

import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.error.CommonErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.PathContainer;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * While a user's {@code mustChangePassword} is set (a first or temporary password), every endpoint
 * answers 403 {@code PASSWORD_CHANGE_REQUIRED} except the exempt ones. One place for the rule, so
 * no controller can forget it.
 *
 * <p>An MVC interceptor rather than a security filter: it runs after authentication, and its
 * exception goes through {@code GlobalExceptionHandler} like any other, so the 403 has the usual
 * problem shape.
 */
@Configuration(proxyBeanMethods = false)
class PasswordChangeGate implements WebMvcConfigurer {

    private final CurrentUser currentUser;
    private final List<PublicEndpoints.Endpoint> exempt;

    PasswordChangeGate(
            CurrentUser currentUser, List<PasswordChangeExemptions> exemptions, List<PublicEndpoints> publicEndpoints) {
        this.currentUser = currentUser;
        this.exempt = Stream.concat(
                        exemptions.stream().flatMap(group -> group.endpoints().stream()),
                        publicEndpoints.stream().flatMap(group -> group.endpoints().stream()))
                .toList();
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                check(request);
                return true;
            }
        });
    }

    void check(HttpServletRequest request) {
        boolean blocked =
                currentUser.find().map(AuthenticatedUser::mustChangePassword).orElse(false);
        if (blocked && !isExempt(request)) {
            throw new ApiException.Forbidden(
                    CommonErrorCode.PASSWORD_CHANGE_REQUIRED, "Change your password to continue.");
        }
    }

    private boolean isExempt(HttpServletRequest request) {
        PathContainer path = PathContainer.parsePath(
                request.getRequestURI().substring(request.getContextPath().length()));
        return exempt.stream().anyMatch(endpoint -> endpoint.matches(request.getMethod(), path));
    }
}
