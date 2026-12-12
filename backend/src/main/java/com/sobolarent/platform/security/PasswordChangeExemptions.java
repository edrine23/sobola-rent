package com.sobolarent.platform.security;

import java.util.Arrays;
import java.util.List;

/**
 * Endpoints a signed-in user who MUST change their password may still call: enough to see who they
 * are, change the password and sign out. Declared by modules as beans, like {@link
 * PublicEndpoints}; public endpoints are always exempt.
 */
public record PasswordChangeExemptions(List<PublicEndpoints.Endpoint> endpoints) {

    public PasswordChangeExemptions {
        endpoints = List.copyOf(endpoints);
    }

    public static PasswordChangeExemptions of(PublicEndpoints.Endpoint... endpoints) {
        return new PasswordChangeExemptions(Arrays.asList(endpoints));
    }
}
