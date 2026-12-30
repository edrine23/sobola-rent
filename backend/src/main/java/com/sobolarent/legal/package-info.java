/**
 * Legal: versioned Terms of Service, Privacy Notice, Landlord Agreement and Subscription Terms, a
 * record of who accepted which exact text, and marketing consents.
 *
 * <p>Published versions never change (a database trigger) and acceptances and consents are only
 * ever added to. A material change is announced to every member ahead of time; once it takes effect
 * a member who has not accepted it is stopped at the door (403 {@code TERMS_ACCEPTANCE_REQUIRED})
 * until they do. Sign-up records the accepted versions through identity's
 * {@link com.sobolarent.identity.SignUpTerms}, which this module implements (ADR 0005).
 *
 * <p>Other modules record and require acceptances, and ask about marketing consent, through
 * {@link com.sobolarent.legal.LegalApi}.
 *
 * <p>See {@code docs/features/legal.md}.
 */
@ApplicationModule(
        displayName = "Legal",
        allowedDependencies = {"identity", "notifications"})
package com.sobolarent.legal;

import org.springframework.modulith.ApplicationModule;
