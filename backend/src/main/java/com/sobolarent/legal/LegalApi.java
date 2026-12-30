package com.sobolarent.legal;

import java.util.UUID;

/**
 * How other modules record and require acceptance of a legal document, and ask before marketing.
 * Every method joins the caller's transaction.
 */
public interface LegalApi {

    /**
     * The member accepts {@code version} of {@code type} as part of another action, such as the
     * landlord application. Records the exact text's hash and where the request came from. Safe to
     * repeat.
     *
     * @throws com.sobolarent.platform.error.ApiException.Conflict {@code LEGAL_VERSION_OUTDATED} when
     *     that version does not exist or is older than the one in force
     */
    void record(UUID userId, LegalDocumentType type, int version);

    /** Has accepted the newest material version in force, or a newer one. False when none is in force. */
    boolean hasAccepted(UUID userId, LegalDocumentType type);

    /**
     * As {@link #hasAccepted}, or throws.
     *
     * @throws com.sobolarent.platform.error.ApiException.Forbidden {@code LEGAL_ACCEPTANCE_REQUIRED}
     */
    void requireAccepted(UUID userId, LegalDocumentType type);

    /**
     * The member agreed to marketing by email. Service messages (codes, decisions, receipts) need no
     * consent: they are part of the contract.
     */
    boolean mayEmail(UUID userId);

    /** The member agreed to marketing by SMS. */
    boolean maySms(UUID userId);
}
