package com.sobolarent.platform.web;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Which browser origins may call the API ({@code app.web.cors.*}). Only the web app needs this;
 * the mobile apps are not browsers and ignore CORS.
 *
 * <p>Empty by default: no cross-origin browser calls at all until an origin is listed, for example
 * {@code CORS_ALLOWED_ORIGINS=https://app.sobolarent.com} (comma-separated). A wildcard is refused, because
 * the API sends credentials.
 */
@ConfigurationProperties(prefix = "app.web.cors")
public record CorsProperties(List<String> allowedOrigins, Duration maxAge) {

    public CorsProperties {
        allowedOrigins = allowedOrigins == null ? List.of() : List.copyOf(allowedOrigins);
        if (allowedOrigins.stream().anyMatch(origin -> origin.contains("*"))) {
            throw new IllegalArgumentException("app.web.cors.allowed-origins must list exact origins, not '*'");
        }
        maxAge = maxAge == null ? Duration.ofHours(1) : maxAge;
    }
}
