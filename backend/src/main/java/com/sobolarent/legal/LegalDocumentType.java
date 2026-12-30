package com.sobolarent.legal;

import java.util.Arrays;
import java.util.Optional;

/** The documents people agree to. Tenancy agreement templates come with tenancy. */
public enum LegalDocumentType {
    TERMS_OF_SERVICE("terms-of-service", true),
    PRIVACY_NOTICE("privacy-notice", true),
    /** Accepted when applying as a landlord (the application fee is non-refundable once paid). */
    LANDLORD_AGREEMENT("landlord-agreement", false),
    /** Accepted with every subscription payment (fees are non-refundable). */
    SUBSCRIPTION_TERMS("subscription-terms", false);

    private final String slug;
    private final boolean everyMember;

    LegalDocumentType(String slug, boolean everyMember) {
        this.slug = slug;
        this.everyMember = everyMember;
    }

    /** How it appears in URLs: {@code /api/v1/legal/terms-of-service}. */
    public String slug() {
        return slug;
    }

    /**
     * Accepted at sign-up, and again after a material change, by every member. The others are
     * accepted when they are used (an application, a payment).
     */
    public boolean everyMember() {
        return everyMember;
    }

    public static Optional<LegalDocumentType> fromSlug(String slug) {
        return Arrays.stream(values()).filter(type -> type.slug.equals(slug)).findFirst();
    }
}
