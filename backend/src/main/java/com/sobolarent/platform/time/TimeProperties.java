package com.sobolarent.platform.time;

import java.time.ZoneId;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Business calendar settings ({@code app.time.*}). Instants are always UTC; this zone only decides
 * "what day is it".
 */
@ConfigurationProperties(prefix = "app.time")
public record TimeProperties(ZoneId businessZone) {

    public static final ZoneId DEFAULT_ZONE = ZoneId.of("Africa/Kampala");

    public TimeProperties {
        businessZone = businessZone == null ? DEFAULT_ZONE : businessZone;
    }
}
