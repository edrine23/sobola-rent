package com.sobolarent.legal.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code app.legal.*}.
 *
 * @param seedPlaceholders publish a placeholder version 1 of each document at start-up when none
 *     exists, so sign-up works locally. Dev and test only: production leaves it off and refuses
 *     sign-ups (503 {@code LEGAL_TERMS_UNAVAILABLE}) until staff publish counsel's text.
 */
@ConfigurationProperties(prefix = "app.legal")
public record LegalProperties(boolean seedPlaceholders) {}
