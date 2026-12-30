package com.sobolarent.legal.application;

import com.sobolarent.legal.LegalDocumentType;
import com.sobolarent.legal.config.LegalProperties;
import com.sobolarent.legal.domain.DocumentStatus;
import com.sobolarent.legal.domain.LegalDocument;
import com.sobolarent.legal.domain.LegalDocumentRepository;
import com.sobolarent.platform.support.AdvisoryLocks;
import com.sobolarent.platform.support.UuidV7;
import com.sobolarent.platform.time.BusinessClock;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * At start-up. With {@code app.legal.seed-placeholders} (dev, test) every document without a
 * published version gets a placeholder version 1, so sign-up works locally. Without it (production)
 * nothing is seeded: sign-up answers 503 {@code LEGAL_TERMS_UNAVAILABLE} until staff publish
 * counsel's text, and a warning is logged at every start until they have.
 */
@Component
class SeedPlaceholderDocuments implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SeedPlaceholderDocuments.class);

    private final LegalDocumentRepository documents;
    private final LegalProperties properties;
    private final AdvisoryLocks locks;
    private final TransactionTemplate transaction;
    private final BusinessClock clock;

    SeedPlaceholderDocuments(
            LegalDocumentRepository documents,
            LegalProperties properties,
            AdvisoryLocks locks,
            TransactionTemplate transaction,
            BusinessClock clock) {
        this.documents = documents;
        this.properties = properties;
        this.locks = locks;
        this.transaction = transaction;
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        transaction.executeWithoutResult(status -> {
            locks.lock("legal:placeholders"); // two instances starting at once
            List<LegalDocumentType> missing = Arrays.stream(LegalDocumentType.values())
                    .filter(type -> !documents.existsByDocumentTypeAndStatus(type, DocumentStatus.PUBLISHED))
                    .toList();
            if (missing.isEmpty()) {
                return;
            }
            if (!properties.seedPlaceholders()) {
                log.warn(
                        "No published version of {}: sign-up stays closed (503 LEGAL_TERMS_UNAVAILABLE) until staff "
                                + "publish them through /api/v1/admin/legal",
                        missing);
                return;
            }
            Instant now = clock.now();
            for (LegalDocumentType type : missing) {
                LegalDocument placeholder = LegalDocument.placeholder(
                        UuidV7.generate(now),
                        type,
                        "PLACEHOLDER " + PublishedVersions.name(type) + " (development only)",
                        "This placeholder stands in for the real text, which counsel will provide. "
                                + "It must never be published in production.",
                        now);
                placeholder.publish(1, true, now, null, now);
                documents.save(placeholder);
            }
            log.info("Seeded placeholder legal documents: {}", missing);
        });
    }
}
