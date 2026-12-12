package com.sobolarent.identity.application;

import com.sobolarent.platform.error.ErrorCode;

/** Error codes of the identity module. Never renamed once released: apps in the field branch on them. */
public enum IdentityErrorCode implements ErrorCode {
    /** 401. Wrong password and unknown account are the same answer on purpose. */
    AUTH_INVALID_CREDENTIALS,
    /** 401. The refresh token is unknown, expired, revoked or was reused: sign in again. */
    AUTH_REFRESH_TOKEN_INVALID,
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
    PASSWORD_TOO_PERSONAL;

    @Override
    public String code() {
        return name();
    }
}
