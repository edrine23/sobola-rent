package com.sobolarent.legal.domain;

import com.sobolarent.legal.LegalDocumentType;
import java.time.Instant;

/** One acceptance as recorded: which exact text, when, and from where. */
public record AcceptanceRecord(
        LegalDocumentType type,
        int version,
        String contentSha256,
        Instant acceptedAt,
        AcceptanceSource source,
        String ipAddress,
        String clientPlatform) {}
