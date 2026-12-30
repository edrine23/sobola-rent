package com.sobolarent.legal.application;

import com.sobolarent.legal.LegalDocumentType;
import com.sobolarent.legal.domain.LegalDocument;
import com.sobolarent.legal.domain.LegalDocumentRepository;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.time.BusinessClock;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;

/** Which version is in force, announced or required: the rules every use case here shares. */
@Component
class PublishedVersions {

    private final LegalDocumentRepository documents;
    private final BusinessClock clock;

    PublishedVersions(LegalDocumentRepository documents, BusinessClock clock) {
        this.documents = documents;
        this.clock = clock;
    }

    /** The highest published version whose date has come. */
    Optional<LegalDocument> inForce(LegalDocumentType type) {
        return documents.findInForce(type, LegalDocument.DEFAULT_LOCALE, clock.now(), Limit.of(1)).stream()
                .findFirst();
    }

    /** The next published version whose date has not come yet. */
    Optional<LegalDocument> upcoming(LegalDocumentType type) {
        return documents.findUpcoming(type, LegalDocument.DEFAULT_LOCALE, clock.now(), Limit.of(1)).stream()
                .findFirst();
    }

    /** A published version by number. */
    Optional<LegalDocument> version(LegalDocumentType type, int version) {
        return documents
                .findByDocumentTypeAndLocaleAndVersionNo(type, LegalDocument.DEFAULT_LOCALE, version)
                .filter(LegalDocument::isPublished);
    }

    /** The newest material version in force: what a member must have accepted (or a newer one). */
    Optional<Integer> required(LegalDocumentType type) {
        return documents.findRequiredVersion(type, LegalDocument.DEFAULT_LOCALE, clock.now());
    }

    static LegalDocumentType type(String slug) {
        return LegalDocumentType.fromSlug(slug)
                .orElseThrow(() -> new ApiException.NotFound(
                        LegalErrorCode.LEGAL_DOCUMENT_NOT_FOUND, "No such legal document: " + slug + "."));
    }

    static ApiException notFound(LegalDocumentType type) {
        return new ApiException.NotFound(
                LegalErrorCode.LEGAL_DOCUMENT_NOT_FOUND, "No published version of the " + name(type) + ".");
    }

    static ApiException outdated(LegalDocumentType type, Integer current) {
        return new ApiException.Conflict(
                LegalErrorCode.LEGAL_VERSION_OUTDATED,
                "That is not the current " + name(type)
                        + (current == null ? "." : " (version " + current + "). Reload it and accept again."));
    }

    /** "terms of service", for error messages. */
    static String name(LegalDocumentType type) {
        return type.slug().replace('-', ' ');
    }
}
