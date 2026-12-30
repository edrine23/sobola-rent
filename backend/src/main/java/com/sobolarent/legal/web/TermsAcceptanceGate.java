package com.sobolarent.legal.web;

import com.sobolarent.legal.application.LegalErrorCode;
import com.sobolarent.legal.application.PendingAcceptances;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.security.AuthenticatedUser;
import com.sobolarent.platform.security.CurrentUser;
import com.sobolarent.platform.security.PasswordChangeExemptions;
import com.sobolarent.platform.security.PublicEndpoints;
import com.sobolarent.platform.security.PublicEndpoints.Endpoint;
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
 * Once a material change takes effect, a member who has not accepted it gets 403 {@code
 * TERMS_ACCEPTANCE_REQUIRED} everywhere except where they can read and accept it, see who they are,
 * change a password and sign out. Built like the platform's password-change gate, and it reuses its
 * exemptions and the public endpoints. Staff are never stopped: they are not members.
 */
@Configuration(proxyBeanMethods = false)
class TermsAcceptanceGate implements WebMvcConfigurer {

    /** Where a member can always go to settle what is pending. */
    static final List<Endpoint> OWN_EXEMPTIONS = List.of(
            Endpoint.get("/api/v1/me/legal"),
            Endpoint.post("/api/v1/me/legal/acceptances"),
            Endpoint.any("/api/v1/me/consents"));

    private final CurrentUser currentUser;
    private final PendingAcceptances pending;
    private final List<Endpoint> exempt;

    TermsAcceptanceGate(
            CurrentUser currentUser,
            PendingAcceptances pending,
            List<PasswordChangeExemptions> passwordExemptions,
            List<PublicEndpoints> publicEndpoints) {
        this.currentUser = currentUser;
        this.pending = pending;
        this.exempt = Stream.of(
                        OWN_EXEMPTIONS.stream(),
                        passwordExemptions.stream().flatMap(group -> group.endpoints().stream()),
                        publicEndpoints.stream().flatMap(group -> group.endpoints().stream()))
                .flatMap(endpoints -> endpoints)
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
        currentUser
                .find()
                .filter(user -> !user.isStaff())
                .map(AuthenticatedUser::id)
                .ifPresent(userId -> {
                    if (!isExempt(request) && !pending.requiredFor(userId).isEmpty()) {
                        throw new ApiException.Forbidden(
                                LegalErrorCode.TERMS_ACCEPTANCE_REQUIRED,
                                "Our terms have changed. Read and accept them to continue.");
                    }
                });
    }

    private boolean isExempt(HttpServletRequest request) {
        PathContainer path = PathContainer.parsePath(
                request.getRequestURI().substring(request.getContextPath().length()));
        return exempt.stream().anyMatch(endpoint -> endpoint.matches(request.getMethod(), path));
    }
}
