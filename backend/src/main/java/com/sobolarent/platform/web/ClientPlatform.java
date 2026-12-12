package com.sobolarent.platform.web;

import java.util.Locale;

/** What kind of app is calling, declared by clients through the {@code X-Client-Platform} header. */
public enum ClientPlatform {
    WEB,
    ANDROID,
    IOS,
    UNKNOWN;

    public static ClientPlatform fromHeader(String value) {
        if (value == null) {
            return UNKNOWN;
        }
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return UNKNOWN;
        }
    }
}
