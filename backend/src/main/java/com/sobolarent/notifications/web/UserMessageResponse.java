package com.sobolarent.notifications.web;

import com.sobolarent.notifications.MessageChannel;
import com.sobolarent.notifications.MessagePriority;
import com.sobolarent.notifications.domain.MessageStatus;
import com.sobolarent.notifications.persistence.OutboxStore;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/** One message sent (or being sent) to an account. Never its content. */
record UserMessageResponse(
        @Schema(example = "019b6a3e-7c1d-7e4a-9b2f-3c5d8e1f0a42")
        UUID id,

        @Schema(description = "What kind of message, `module.what`", example = "identity.verification_code")
        String type,

        @Schema(example = "SMS") MessageChannel channel,
        @Schema(example = "CRITICAL") MessagePriority priority,

        @Schema(description = "The address or number, masked", example = "+256******567")
        String recipient,

        @Schema(description = "PENDING, SENDING, SENT, FAILED or EXPIRED", example = "SENT")
        MessageStatus status,

        @Schema(description = "Delivery attempts so far", example = "1")
        int attempts,

        @Schema(example = "2026-12-29T08:15:30Z") Instant createdAt,

        @Schema(description = "When the next try is due; null once finished", example = "2026-12-29T08:16:00Z")
        Instant nextAttemptAt,

        @Schema(description = "After this it is never sent", example = "2026-12-29T08:30:30Z")
        Instant expiresAt,

        @Schema(description = "When it was sent, failed or expired", example = "2026-12-29T08:15:31Z")
        Instant finishedAt,

        @Schema(
                description = "Why the last attempt failed (no personal data)",
                example = "Africa's Talking: InsufficientBalance (405)")
        String lastError) {

    static UserMessageResponse of(OutboxStore.Entry entry) {
        return new UserMessageResponse(
                entry.id(),
                entry.type(),
                entry.channel(),
                entry.priority(),
                entry.recipient(),
                entry.status(),
                entry.attempts(),
                entry.createdAt(),
                entry.nextAttemptAt(),
                entry.expiresAt(),
                entry.finishedAt(),
                entry.lastError());
    }
}
