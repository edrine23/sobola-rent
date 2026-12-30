package com.sobolarent.verification.application;

import com.sobolarent.identity.MemberAccount;
import com.sobolarent.notifications.MessagePriority;
import com.sobolarent.notifications.NotificationsApi;
import com.sobolarent.notifications.OutboundMessage;
import com.sobolarent.verification.domain.RejectionReason;
import java.time.Duration;
import java.util.Locale;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;

/**
 * The member hears about every decision by email and, when the account has a phone, by SMS. The
 * words are in {@code messages.properties} under {@code notification.verification.*} and
 * {@code verification.rejection.*}. Messages go to the outbox inside the deciding transaction, so
 * they leave if and only if the decision commits.
 */
@Component
class VerificationMessages {

    static final String APPROVED = "verification.approved";
    static final String REJECTED = "verification.rejected";
    static final String REVOKED = "verification.revoked";
    static final Duration TTL = Duration.ofHours(24);

    private final NotificationsApi notifications;
    private final MessageSource messages;

    VerificationMessages(NotificationsApi notifications, MessageSource messages) {
        this.notifications = notifications;
        this.messages = messages;
    }

    void approved(MemberAccount to) {
        send(to, APPROVED, to.firstName());
    }

    void rejected(MemberAccount to, RejectionReason reason, String note) {
        String why = text("verification.rejection." + reason.name());
        String noteLine = note == null ? "" : text("verification.rejection.note", note);
        String next = text(
                reason.blocksResubmission()
                        ? "verification.rejection.next.support"
                        : "verification.rejection.next.resubmit");
        send(to, REJECTED, to.firstName(), why, noteLine, next);
    }

    void revoked(MemberAccount to) {
        send(to, REVOKED, to.firstName());
    }

    private void send(MemberAccount to, String type, String... args) {
        notifications.send(OutboundMessage.email(to.email(), type, MessagePriority.NORMAL, TTL, to.id(), args));
        if (to.phone() != null) {
            notifications.send(OutboundMessage.sms(to.phone(), type, MessagePriority.NORMAL, TTL, to.id(), args));
        }
    }

    private String text(String key, Object... args) {
        return messages.getMessage(key, args.length == 0 ? null : args, Locale.ENGLISH);
    }
}
