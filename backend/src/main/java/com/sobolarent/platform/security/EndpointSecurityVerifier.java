package com.sobolarent.platform.security;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.http.HttpMethod;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Inspects every controller method of our application once at start-up, and refuses to start if
 * any breaks {@link EndpointSecurityRules}. Forgetting {@code @PreAuthorize} is therefore a
 * start-up failure in development, in CI and in every integration test, never a silently open
 * endpoint.
 */
@Component
class EndpointSecurityVerifier implements SmartInitializingSingleton {

    /** Only our own controllers: {@code com.sobolarent.*}. */
    static final String BASE_PACKAGE = "com.sobolarent.";

    private final RequestMappingHandlerMapping handlerMapping;
    private final List<PublicEndpoints> publicEndpoints;

    EndpointSecurityVerifier(
            @Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping handlerMapping,
            List<PublicEndpoints> publicEndpoints) {
        this.handlerMapping = handlerMapping;
        this.publicEndpoints = publicEndpoints;
    }

    @Override
    public void afterSingletonsInstantiated() {
        List<EndpointSecurityRules.Endpoint> endpoints = handlerMapping.getHandlerMethods().entrySet().stream()
                .filter(entry -> entry.getValue().getBeanType().getName().startsWith(BASE_PACKAGE))
                .map(EndpointSecurityVerifier::describe)
                .toList();
        List<PublicEndpoints.Endpoint> declaredPublic = publicEndpoints.stream()
                .flatMap(group -> group.endpoints().stream())
                .toList();
        List<String> violations = EndpointSecurityRules.violations(endpoints, declaredPublic, Permissions::isKnown);
        if (!violations.isEmpty()) {
            throw new IllegalStateException("Endpoint security check failed:\n - " + String.join("\n - ", violations));
        }
    }

    private static EndpointSecurityRules.Endpoint describe(Map.Entry<RequestMappingInfo, HandlerMethod> entry) {
        RequestMappingInfo info = entry.getKey();
        HandlerMethod method = entry.getValue();
        PreAuthorize annotation = AnnotatedElementUtils.findMergedAnnotation(method.getMethod(), PreAuthorize.class);
        if (annotation == null) {
            annotation = AnnotatedElementUtils.findMergedAnnotation(method.getBeanType(), PreAuthorize.class);
        }
        Set<HttpMethod> methods = info.getMethodsCondition().getMethods().stream()
                .map(RequestMethod::asHttpMethod)
                .collect(Collectors.toSet());
        String handler =
                method.getBeanType().getSimpleName() + "#" + method.getMethod().getName();
        return new EndpointSecurityRules.Endpoint(
                handler, methods, info.getPatternValues(), annotation == null ? null : annotation.value());
    }
}
