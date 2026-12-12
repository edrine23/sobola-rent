package com.sobolarent.platform.error;

/** One entry of the {@code errors} list in a {@code VALIDATION_FAILED} problem response. */
public record FieldViolation(String field, String message) {}
