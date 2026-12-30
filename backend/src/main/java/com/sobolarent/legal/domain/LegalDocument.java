package com.sobolarent.legal.domain;

import com.sobolarent.legal.LegalDocumentType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * One version of a legal document. A DRAFT is edited freely; publishing gives it the next number, a
 * hash of its exact text and the date it takes effect, and from then on the database refuses any
 * change to its text (trigger in V016). A new wording is a new version.
 */
@Getter
@Entity
@Table(name = "legal_document")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LegalDocument {

    /** Only English for now; the column is ready for Luganda and Swahili. */
    public static final String DEFAULT_LOCALE = "en";

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "document_type", nullable = false, updatable = false)
    private LegalDocumentType documentType;

    @Column(name = "locale", nullable = false, updatable = false)
    private String locale;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private DocumentStatus status;

    @Column(name = "version_no")
    private Integer versionNo;

    @Column(name = "title", nullable = false)
    private String title;

    @Column(name = "body", nullable = false, columnDefinition = "text")
    private String body;

    @Column(name = "summary_of_changes")
    private String summaryOfChanges;

    @Column(name = "material", nullable = false)
    private boolean material;

    @Column(name = "content_sha256", columnDefinition = "bpchar(64)")
    private String contentSha256;

    @Column(name = "effective_at")
    private Instant effectiveAt;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "published_by")
    private UUID publishedBy;

    @Column(name = "placeholder", nullable = false, updatable = false)
    private boolean placeholder;

    @Column(name = "notice_cursor")
    private UUID noticeCursor;

    @Column(name = "notices_completed_at")
    private Instant noticesCompletedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    private LegalDocument(
            UUID id,
            LegalDocumentType type,
            String title,
            String body,
            String summaryOfChanges,
            boolean placeholder,
            Instant now) {
        this.id = Objects.requireNonNull(id, "id");
        this.documentType = Objects.requireNonNull(type, "type");
        this.locale = DEFAULT_LOCALE;
        this.status = DocumentStatus.DRAFT;
        this.placeholder = placeholder;
        this.createdAt = now;
        edit(title, body, summaryOfChanges, now);
    }

    public static LegalDocument draft(
            UUID id, LegalDocumentType type, String title, String body, String summaryOfChanges, Instant now) {
        return new LegalDocument(id, type, title, body, summaryOfChanges, false, now);
    }

    /** Development and test only: production never seeds documents. */
    public static LegalDocument placeholder(UUID id, LegalDocumentType type, String title, String body, Instant now) {
        return new LegalDocument(id, type, title, body, null, true, now);
    }

    /** Replaces a draft's text. */
    public void edit(String title, String body, String summaryOfChanges, Instant now) {
        requireDraft();
        this.title = Objects.requireNonNull(title, "title");
        this.body = Objects.requireNonNull(body, "body");
        this.summaryOfChanges = summaryOfChanges;
        this.updatedAt = now;
    }

    /**
     * DRAFT to PUBLISHED. Version 1 is always material: nobody has accepted anything yet. Only a
     * material change after version 1 needs notices sent.
     */
    public void publish(int versionNo, boolean material, Instant effectiveAt, UUID publishedBy, Instant now) {
        requireDraft();
        this.status = DocumentStatus.PUBLISHED;
        this.versionNo = versionNo;
        this.material = material || versionNo == 1;
        this.effectiveAt = Objects.requireNonNull(effectiveAt, "effectiveAt");
        this.publishedAt = Objects.requireNonNull(now, "now");
        this.publishedBy = publishedBy;
        this.contentSha256 = hash(title, body);
        if (!this.material || versionNo == 1) {
            this.noticesCompletedAt = now;
        }
        this.updatedAt = now;
    }

    /** The notice job told every member up to {@code cursor}. */
    public void noticesSentUpTo(UUID cursor, Instant now) {
        this.noticeCursor = Objects.requireNonNull(cursor, "cursor");
        this.updatedAt = now;
    }

    public void noticesCompleted(Instant now) {
        this.noticesCompletedAt = now;
        this.updatedAt = now;
    }

    public boolean isPublished() {
        return status == DocumentStatus.PUBLISHED;
    }

    public boolean isInForce(Instant now) {
        return isPublished() && !effectiveAt.isAfter(now);
    }

    /** What the hash covers: exactly what the person read, the title, a blank line, the body. */
    public static String hash(String title, String body) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((title + "\n\n" + body).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is required by every Java runtime", ex);
        }
    }

    private void requireDraft() {
        if (status != DocumentStatus.DRAFT) {
            throw new IllegalStateException("A published legal document never changes: publish a new version");
        }
    }
}
