package com.sobolarent.notifications;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.Test;

/** A message is checked when it is built, and never prints its recipient or arguments. */
class OutboundMessageTest {

    @Test
    void aWellFormedMessageIsAccepted() {
        OutboundMessage sms = OutboundMessage.sms(
                "+256772123456",
                "identity.verification_code",
                MessagePriority.CRITICAL,
                Duration.ofMinutes(15),
                null,
                "482913");

        assertThat(sms.channel()).isEqualTo(MessageChannel.SMS);
        assertThat(sms.args()).containsExactly("482913");
        assertThat(sms.maskedRecipient()).isEqualTo("+256******456");
    }

    @Test
    void badTypesRecipientsAndLifetimesAreRefused() {
        assertThatThrownBy(() -> OutboundMessage.email(
                        "a@example.com", "NoDots", MessagePriority.NORMAL, Duration.ofHours(1), null))
                .hasMessageContaining("module.what");
        assertThatThrownBy(() ->
                        OutboundMessage.email(" ", "test.message", MessagePriority.NORMAL, Duration.ofHours(1), null))
                .hasMessageContaining("recipient");
        assertThatThrownBy(() -> OutboundMessage.email(
                        "a@example.com", "test.message", MessagePriority.NORMAL, Duration.ofDays(4), null))
                .hasMessageContaining("at most");
        assertThatThrownBy(() -> OutboundMessage.email(
                        "a@example.com", "test.message", MessagePriority.NORMAL, Duration.ZERO, null))
                .hasMessageContaining("positive");
    }

    @Test
    void toStringHidesTheRecipientAndTheArguments() {
        OutboundMessage email = OutboundMessage.email(
                "jane.akello@example.com",
                "test.message",
                MessagePriority.CRITICAL,
                Duration.ofMinutes(15),
                null,
                "771204");

        assertThat(email.toString())
                .doesNotContain("jane.akello")
                .doesNotContain("771204")
                .contains("j***@example.com");
    }
}
