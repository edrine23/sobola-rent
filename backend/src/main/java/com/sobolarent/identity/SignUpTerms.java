package com.sobolarent.identity;

import java.util.UUID;

/**
 * What sign-up needs from whoever owns the terms: recording that the new member accepted the Terms
 * of Service and the Privacy Notice versions they were shown. Identity owns this interface and the
 * legal module implements it, so identity never depends on legal (ADR 0005).
 *
 * <p>Called inside the sign-up transaction: when it throws, no account is created and no code is
 * sent.
 */
public interface SignUpTerms {

    /**
     * @throws com.sobolarent.platform.error.ApiException.Conflict {@code LEGAL_VERSION_OUTDATED} when
     *     either version is no longer the one in force (the app reloads and shows the new text)
     * @throws com.sobolarent.platform.error.ApiException.ServiceUnavailable {@code
     *     LEGAL_TERMS_UNAVAILABLE} when nothing is published yet
     */
    void recordAcceptance(UUID userId, int termsVersion, int privacyVersion);
}
