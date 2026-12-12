package com.sobolarent.platform.security;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.support.StaticWebApplicationContext;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/** The verifier reads real controller mappings and refuses to start on an unprotected endpoint. */
class EndpointSecurityVerifierTest {

    @RestController
    static class ProtectedController {
        @GetMapping("/api/v1/admin/things")
        @PreAuthorize("hasAuthority('settings:read')")
        String list() {
            return "ok";
        }

        @PostMapping("/api/v1/auth/login")
        String login() {
            return "ok";
        }
    }

    @RestController
    static class ForgottenController {
        @GetMapping("/api/v1/admin/forgotten")
        String forgotten() {
            return "oops";
        }
    }

    @RestController
    @PreAuthorize("hasAuthority('settings:read')")
    static class ClassLevelController {
        @GetMapping("/api/v1/admin/class-level")
        String get() {
            return "ok";
        }
    }

    private static EndpointSecurityVerifier verifierFor(Class<?>... controllers) {
        StaticWebApplicationContext context = new StaticWebApplicationContext();
        for (Class<?> controller : controllers) {
            context.registerSingleton(controller.getSimpleName(), controller);
        }
        context.refresh();
        RequestMappingHandlerMapping mapping = new RequestMappingHandlerMapping();
        mapping.setApplicationContext(context);
        mapping.afterPropertiesSet();
        return new EndpointSecurityVerifier(
                mapping, List.of(PublicEndpoints.of(PublicEndpoints.Endpoint.post("/api/v1/auth/login"))));
    }

    @Test
    void startsWhenEveryEndpointHasAPermissionOrIsPublic() {
        assertThatCode(() -> verifierFor(ProtectedController.class, ClassLevelController.class)
                        .afterSingletonsInstantiated())
                .doesNotThrowAnyException();
    }

    @Test
    void refusesToStartOnAnEndpointWithNeither() {
        assertThatThrownBy(() -> verifierFor(ProtectedController.class, ForgottenController.class)
                        .afterSingletonsInstantiated())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ForgottenController#forgotten has no @PreAuthorize");
    }
}
