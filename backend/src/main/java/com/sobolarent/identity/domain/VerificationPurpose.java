package com.sobolarent.identity.domain;

/**
 * What a one-time code is for. A code works only for its own purpose and its own account: an
 * email-verification code cannot reset a password.
 */
public enum VerificationPurpose {
    EMAIL_VERIFICATION,
    PHONE_VERIFICATION,
    /** Sent to whichever channel the person typed. */
    PASSWORD_RESET,
    /** Sent to the NEW address; the current one keeps working until the code confirms the change. */
    EMAIL_CHANGE,
    PHONE_CHANGE;

    /** Verifying the account's current address on this channel. */
    public static VerificationPurpose verification(DeliveryChannel channel) {
        return channel == DeliveryChannel.EMAIL ? EMAIL_VERIFICATION : PHONE_VERIFICATION;
    }

    /** Moving the account to a new address on this channel. */
    public static VerificationPurpose change(DeliveryChannel channel) {
        return channel == DeliveryChannel.EMAIL ? EMAIL_CHANGE : PHONE_CHANGE;
    }
}
