package com.sobolarent.legal.application;

import com.sobolarent.platform.error.ErrorCode;

/** Error codes of the legal module. Never renamed once released: apps branch on them. */
public enum LegalErrorCode implements ErrorCode {
    /** 404. No such document, version, or nothing published for it yet. */
    LEGAL_DOCUMENT_NOT_FOUND,
    /** 503. No Terms of Service or Privacy Notice published yet: sign-up is closed until there are. */
    LEGAL_TERMS_UNAVAILABLE,
    /** 409. That version is no longer the current one: reload the text, show it, accept again. */
    LEGAL_VERSION_OUTDATED,
    /** 403. A material change took effect: read GET /me/legal, show what is pending, accept it. */
    TERMS_ACCEPTANCE_REQUIRED,
    /** 403. This action needs a document accepted first (such as the landlord agreement). */
    LEGAL_ACCEPTANCE_REQUIRED,
    /** 404. There is no draft of this document. */
    LEGAL_DRAFT_NOT_FOUND,
    /** 422. A material change must be announced LEGAL_MATERIAL_NOTICE_DAYS ahead. */
    LEGAL_EFFECTIVE_DATE_TOO_SOON,
    /** 422. A new version cannot take effect in the past. */
    LEGAL_EFFECTIVE_DATE_IN_PAST,
    /** 404. No such account (the same code identity answers). */
    USER_NOT_FOUND;

    @Override
    public String code() {
        return name();
    }
}
