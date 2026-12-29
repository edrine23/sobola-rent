package com.sobolarent.identity.application;

import com.sobolarent.platform.error.ErrorCode;

/** Error codes of the identity module. Never renamed once released: apps in the field branch on them. */
public enum IdentityErrorCode implements ErrorCode {
    /** 401. Wrong password and unknown account are the same answer on purpose. */
    AUTH_INVALID_CREDENTIALS,
    /** 401. The refresh token is unknown, expired, revoked or was reused: sign in again. */
    AUTH_REFRESH_TOKEN_INVALID,
    /** 429 with Retry-After. Too many wrong passwords for this email/phone (or account): wait. */
    AUTH_TOO_MANY_ATTEMPTS,
    /** 403, after a correct password. */
    ACCOUNT_SUSPENDED,
    /** 403, after a correct password. */
    ACCOUNT_DEACTIVATED,
    /** 409. */
    EMAIL_ALREADY_REGISTERED,
    /** 409. */
    PHONE_ALREADY_REGISTERED,
    /** 422. Staff addresses cannot self-register; staff accounts are created by an admin. */
    STAFF_EMAIL_NOT_ALLOWED,
    /** 403. A web refresh or sign-out did not come from the Sobola web app. */
    ORIGIN_NOT_ALLOWED,
    /** 422. */
    CURRENT_PASSWORD_INCORRECT,
    /** 422. The new password is the current one. */
    PASSWORD_REUSED,
    /** 422. The password contains the person's name, email or phone number. */
    PASSWORD_TOO_PERSONAL,
    /** 404. Not one of my live sessions (someone else's looks the same). */
    SESSION_NOT_FOUND,
    /** 422. The code is wrong; the same code may be tried again until the tries run out. */
    VERIFICATION_CODE_INVALID,
    /** 422. No usable code: expired, used, replaced or out of tries. Ask for a new one. */
    VERIFICATION_CODE_EXPIRED,
    /** 429 with Retry-After. A code was sent too recently, or too many were sent. */
    VERIFICATION_SEND_LIMIT,
    /** 409. Phone verification for an account that has no phone number. */
    NO_PHONE_ON_ACCOUNT,
    /** 422. The new email or phone is the current one. */
    CONTACT_UNCHANGED,
    /** 422. Staff accounts must keep an organisation email address. */
    STAFF_EMAIL_REQUIRED;

    @Override
    public String code() {
        return name();
    }
}
