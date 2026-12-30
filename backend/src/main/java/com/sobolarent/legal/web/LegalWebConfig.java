package com.sobolarent.legal.web;

import com.sobolarent.platform.security.PublicEndpoints;
import com.sobolarent.platform.security.PublicEndpoints.Endpoint;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Anyone may read the legal documents, before signing up too. */
@Configuration(proxyBeanMethods = false)
class LegalWebConfig {

    @Bean
    PublicEndpoints legalPublicEndpoints() {
        return PublicEndpoints.of(Endpoint.get("/api/v1/legal/**"));
    }
}
