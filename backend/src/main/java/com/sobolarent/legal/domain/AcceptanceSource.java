package com.sobolarent.legal.domain;

/** Where an acceptance was given. */
public enum AcceptanceSource {
    /** Signing up accepts the Terms of Service and Privacy Notice in force. */
    SIGNUP,
    /** The member accepted when asked, after a change. */
    PROMPT,
    /** Accepted as part of another action, such as the landlord application. */
    APPLICATION
}
