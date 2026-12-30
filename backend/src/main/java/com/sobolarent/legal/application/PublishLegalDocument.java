package com.sobolarent.legal.application;

import com.sobolarent.legal.LegalDocumentType;
import com.sobolarent.legal.config.LegalSettings;
import com.sobolarent.legal.domain.LegalDocument;
import com.sobolarent.legal.domain.LegalDocumentRepository;
import com.sobolarent.platform.audit.AuditTrail;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.security.CurrentUser;
import com.sobolarent.platform.settings.Settings;
import com.sobolarent.platform.support.AdvisoryLocks;
import com.sobolarent.platform.time.BusinessClock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Staff (legal:manage): the draft becomes the next version. A material change takes effect no
 * sooner than LEGAL_MATERIAL_NOTICE_DAYS after publishing, so every member can be told first;
 * version 1 and minor changes may take effect at once.
 */
@Component
public class PublishLegalDocument {

    public static final String AUDIT_ACTION = "legal.published";

    /** A request built a moment ago may say "now" a little late. */
    static final Duration PAST_TOLERANCE = Duration.ofMinutes(1);

    private final LegalDocumentRepository documents;
    private final PendingAcceptances pending;
    private final AdvisoryLocks locks;
    private final Settings settings;
    private final CurrentUser currentUser;
    private final AuditTrail auditTrail;
    private final BusinessClock clock;

    PublishLegalDocument(
            LegalDocumentRepository documents,
            PendingAcceptances pending,
            AdvisoryLocks locks,
            Settings settings,
            CurrentUser currentUser,
            AuditTrail auditTrail,
            BusinessClock clock) {
        this.documents = documents;
        this.pending = pending;
        this.locks = locks;
        this.settings = settings;
        this.currentUser = currentUser;
        this.auditTrail = auditTrail;
        this.clock = clock;
    }

    /**
     * @param material everyone must accept it again once it takes effect (version 1 always is)
     * @param effectiveAt when it takes effect; null means now, or for a material change the earliest
     *     date allowed
     */
    @Transactional
    public PublishedDocument handle(String slug, boolean material, Instant effectiveAt) {
        LegalDocumentType type = PublishedVersions.type(slug);
        locks.lock("legal:" + type); // two publishes at once must not both become version N
        LegalDocument draft =
                documents.findDraft(type, LegalDocument.DEFAULT_LOCALE).orElseThrow(() -> EditLegalDraft.noDraft(type));
        int next =
                documents.findHighestVersion(type, LegalDocument.DEFAULT_LOCALE).orElse(0) + 1;
        boolean isMaterial = material || next == 1;
        Instant now = clock.now();
        Instant earliest = isMaterial && next > 1
                ? now.plus(Duration.ofDays(settings.get(LegalSettings.MATERIAL_NOTICE_DAYS)))
                : now;
        Instant effective = effectiveAt == null ? earliest : effectiveAt;
        if (effective.isBefore(now.minus(PAST_TOLERANCE))) {
            throw new ApiException.BusinessRuleViolation(
                    LegalErrorCode.LEGAL_EFFECTIVE_DATE_IN_PAST, "A new version cannot take effect in the past.");
        }
        if (effective.isBefore(earliest.minus(PAST_TOLERANCE))) {
            throw new ApiException.BusinessRuleViolation(
                    LegalErrorCode.LEGAL_EFFECTIVE_DATE_TOO_SOON,
                    "A material change takes effect no sooner than " + earliest + ", so members can be told first.");
        }
        draft.publish(
                next,
                isMaterial,
                effective.isBefore(now) ? now : effective,
                currentUser.require().id(),
                now);
        documents.flush();

        auditTrail.record(
                currentUser.actor(),
                AUDIT_ACTION,
                "LEGAL_DOCUMENT",
                draft.getId().toString(),
                Map.of(
                        "type", type.name(),
                        "version", next,
                        "material", draft.isMaterial(),
                        "effectiveAt", draft.getEffectiveAt().toString(),
                        "sha256", draft.getContentSha256()));
        if (draft.isInForce(now)) {
            pending.evictAllAfterCommit();
        }
        return PublishedDocument.of(draft, null);
    }
}
