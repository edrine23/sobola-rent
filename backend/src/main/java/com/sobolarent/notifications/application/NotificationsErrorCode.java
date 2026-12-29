package com.sobolarent.notifications.application;

import com.sobolarent.platform.error.ErrorCode;

/** Error codes of the notifications module. Never renamed once released: apps branch on them. */
public enum NotificationsErrorCode implements ErrorCode {
    /** 404. No account has this id. */
    USER_NOT_FOUND;

    @Override
    public String code() {
        return name();
    }
}
