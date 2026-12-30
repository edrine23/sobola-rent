package com.sobolarent.legal.application;

import com.sobolarent.legal.LegalDocumentType;
import com.sobolarent.legal.domain.LegalDocument;
import com.sobolarent.legal.domain.LegalDocumentRepository;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Reading the documents: anyone may, before signing up too. */
@Component
public class ViewLegalDocument {

    private final PublishedVersions versions;
    private final LegalDocumentRepository documents;

    ViewLegalDocument(PublishedVersions versions, LegalDocumentRepository documents) {
        this.versions = versions;
        this.documents = documents;
    }

    /** The version in force, with the next one when it is already announced. */
    @Transactional(readOnly = true)
    public PublishedDocument current(String slug) {
        LegalDocumentType type = PublishedVersions.type(slug);
        LegalDocument document = versions.inForce(type).orElseThrow(() -> PublishedVersions.notFound(type));
        return PublishedDocument.of(
                document, versions.upcoming(type).map(UpcomingVersion::of).orElse(null));
    }

    /** One published version: never changes once published. */
    @Transactional(readOnly = true)
    public PublishedDocument version(String slug, int version) {
        LegalDocumentType type = PublishedVersions.type(slug);
        return versions.version(type, version)
                .map(document -> PublishedDocument.of(document, null))
                .orElseThrow(() -> PublishedVersions.notFound(type));
    }

    /** Every published version, newest first (announced ones included). */
    @Transactional(readOnly = true)
    public List<VersionSummary> history(String slug) {
        LegalDocumentType type = PublishedVersions.type(slug);
        return documents.findHistory(type, LegalDocument.DEFAULT_LOCALE).stream()
                .map(VersionSummary::of)
                .toList();
    }
}
