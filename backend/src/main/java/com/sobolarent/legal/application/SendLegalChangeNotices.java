package com.sobolarent.legal.application;

import com.sobolarent.identity.IdentityApi;
import com.sobolarent.identity.MemberAccount;
import com.sobolarent.legal.domain.LegalDocument;
import com.sobolarent.legal.domain.LegalDocumentRepository;
import com.sobolarent.notifications.MessagePriority;
import com.sobolarent.notifications.NotificationsApi;
import com.sobolarent.notifications.OutboundMessage;
import com.sobolarent.platform.time.BusinessClock;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Tells every active member by email about an announced material change, in batches of 200, one
 * transaction per batch. A cursor on the version records how far it got, so a crash or a restart
 * carries on where it stopped and nobody is told twice. The words are in {@code messages.properties}
 * under {@code notification.legal.material_change.*}.
 */
@Component
public class SendLegalChangeNotices {

    static final String MESSAGE_TYPE = "legal.material_change";
    static final int BATCH = 200;

    private static final Logger log = LoggerFactory.getLogger(SendLegalChangeNotices.class);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH);

    private final LegalDocumentRepository documents;
    private final IdentityApi identity;
    private final NotificationsApi notifications;
    private final MessageSource messages;
    private final TransactionTemplate transaction;
    private final BusinessClock clock;

    SendLegalChangeNotices(
            LegalDocumentRepository documents,
            IdentityApi identity,
            NotificationsApi notifications,
            MessageSource messages,
            TransactionTemplate transaction,
            BusinessClock clock) {
        this.documents = documents;
        this.identity = identity;
        this.notifications = notifications;
        this.messages = messages;
        this.transaction = transaction;
        this.clock = clock;
    }

    public void handle() {
        for (UUID documentId : documents.findIdsWithNoticesPending()) {
            try {
                while (Boolean.TRUE.equals(transaction.execute(status -> nextBatch(documentId)))) {
                    // one batch per transaction until the version reports it is done
                }
            } catch (RuntimeException ex) {
                log.error(
                        "Legal change notices for {} failed; the next run carries on from the cursor", documentId, ex);
            }
        }
    }

    /** @return true when more members may remain */
    private boolean nextBatch(UUID documentId) {
        LegalDocument document = documents.findById(documentId).orElseThrow();
        if (document.getNoticesCompletedAt() != null) {
            return false;
        }
        Instant now = clock.now();
        UUID cursor = document.getNoticeCursor() == null ? IdentityApi.FIRST : document.getNoticeCursor();
        List<MemberAccount> batch = identity.activeMembersAfter(cursor, BATCH);
        batch.forEach(member -> notifications.send(notice(member, document)));
        if (!batch.isEmpty()) {
            document.noticesSentUpTo(batch.getLast().id(), now);
        }
        if (batch.size() < BATCH) {
            document.noticesCompleted(now);
            return false;
        }
        return true;
    }

    private OutboundMessage notice(MemberAccount member, LegalDocument document) {
        String name = messages.getMessage(
                "legal.document." + document.getDocumentType().name(), null, Locale.ENGLISH);
        String when = DATE.format(document.getEffectiveAt().atZone(clock.zone()));
        String summary = document.getSummaryOfChanges() == null
                ? ""
                : messages.getMessage(
                        "legal.notice.summary", new Object[] {document.getSummaryOfChanges()}, Locale.ENGLISH);
        return OutboundMessage.email(
                member.email(),
                MESSAGE_TYPE,
                MessagePriority.NORMAL,
                OutboundMessage.MAX_TTL,
                member.id(),
                member.firstName(),
                name,
                String.valueOf(document.getVersionNo()),
                when,
                summary);
    }
}
