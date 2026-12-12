package com.sobolarent.identity.config;

import java.util.Map;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Passwords are stored as bcrypt hashes with an algorithm prefix, e.g. {@code {bcrypt}$2a$12$...}.
 * The prefix lets us move to a stronger algorithm later: new hashes use it, and old ones are
 * upgraded when their owner next signs in.
 */
@Configuration(proxyBeanMethods = false)
class PasswordConfig {

    static final int BCRYPT_STRENGTH = 12;

    @Bean
    PasswordEncoder passwordEncoder() {
        return new DelegatingPasswordEncoder("bcrypt", Map.of("bcrypt", new BCryptPasswordEncoder(BCRYPT_STRENGTH)));
    }
}
