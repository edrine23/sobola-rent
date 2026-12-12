package com.sobolarent.identity.application;

import com.sobolarent.identity.domain.SobolaId;
import com.sobolarent.identity.domain.UserRepository;
import java.security.SecureRandom;
import org.springframework.stereotype.Component;

/**
 * Picks a Sobola ID nobody has yet. With 34 billion values a clash is vanishingly rare, so a few
 * attempts are plenty; the unique index remains the real guarantee. {@link SecureRandom}: ids must
 * not be predictable from earlier ones.
 */
@Component
class SobolaIdIssuer {

    private static final int MAX_ATTEMPTS = 5;

    private final UserRepository users;
    private final SecureRandom random = new SecureRandom();

    SobolaIdIssuer(UserRepository users) {
        this.users = users;
    }

    String next() {
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            String candidate = SobolaId.generate(random);
            if (!users.existsBySobolaId(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("No unused Sobola ID found in " + MAX_ATTEMPTS + " attempts");
    }
}
