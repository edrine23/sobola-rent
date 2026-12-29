package com.sobolarent.identity.web;

import com.sobolarent.platform.security.PasswordChangeExemptions;
import com.sobolarent.platform.security.PublicEndpoints;
import com.sobolarent.platform.security.PublicEndpoints.Endpoint;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Which identity endpoints need no token, and which still work during a forced password change. */
@Configuration(proxyBeanMethods = false)
class IdentityWebConfig {

    @Bean
    PublicEndpoints identityPublicEndpoints() {
        return PublicEndpoints.of(
                Endpoint.post("/api/v1/auth/register"),
                Endpoint.post("/api/v1/auth/login"),
                Endpoint.post("/api/v1/auth/refresh"),
                Endpoint.post("/api/v1/auth/logout"),
                Endpoint.post("/api/v1/auth/password/forgot"),
                Endpoint.post("/api/v1/auth/password/reset"),
                Endpoint.post("/api/v1/auth/staff-invitation/accept"));
    }

    @Bean
    PasswordChangeExemptions identityPasswordChangeExemptions() {
        return PasswordChangeExemptions.of(Endpoint.get("/api/v1/me"), Endpoint.post("/api/v1/me/password"));
    }
}
