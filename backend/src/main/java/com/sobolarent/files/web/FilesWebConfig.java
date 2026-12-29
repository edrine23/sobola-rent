package com.sobolarent.files.web;

import com.sobolarent.platform.security.PublicEndpoints;
import com.sobolarent.platform.security.PublicEndpoints.Endpoint;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The content endpoint needs no token: its signed link, or the file being public, is the permission. */
@Configuration(proxyBeanMethods = false)
class FilesWebConfig {

    @Bean
    PublicEndpoints filesPublicEndpoints() {
        return PublicEndpoints.of(Endpoint.get("/api/v1/files/*/content"));
    }
}
