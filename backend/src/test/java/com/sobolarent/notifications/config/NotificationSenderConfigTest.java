package com.sobolarent.notifications.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sobolarent.notifications.delivery.LogNotificationSender;
import com.sobolarent.notifications.domain.EmailSender;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

/** The log senders never run in production, and bad settings stop the start. */
class NotificationSenderConfigTest {

    private static final String KEY = Base64.getEncoder().encodeToString(new byte[32]);

    private final NotificationSenderConfig config = new NotificationSenderConfig();
    private final NotificationProperties logOnly = new NotificationProperties(KEY, null, null, null, null, null);

    @Test
    void theLogSendersAreRefusedInProd() {
        MockEnvironment prod = new MockEnvironment();
        prod.setActiveProfiles("prod");

        assertThatThrownBy(() -> config.emailSender(logOnly, prod, null, new LogNotificationSender()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("never run in production");
        assertThatThrownBy(() -> config.smsSender(logOnly, prod, null, new LogNotificationSender()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("never run in production");
    }

    @Test
    void theLogSendersAreFineOutsideProd() {
        LogNotificationSender log = new LogNotificationSender();

        config.emailSender(logOnly, new MockEnvironment(), null, log)
                .send(new EmailSender.EmailMessage("a@example.com", "s", "b"));

        assertThat(log.sentTo("a@example.com")).hasSize(1);
    }

    @Test
    void missingOrWeakSettingsStopTheStart() {
        assertThatThrownBy(() -> new NotificationProperties(null, null, null, null, null, null))
                .hasMessageContaining("NOTIFICATION_ENCRYPTION_KEY");
        assertThatThrownBy(() -> new NotificationProperties("c2hvcnQ=", null, null, null, null, null))
                .hasMessageContaining("NOTIFICATION_ENCRYPTION_KEY");
        assertThatThrownBy(() -> new NotificationProperties.Sms(
                        NotificationProperties.SmsProvider.AFRICASTALKING,
                        new NotificationProperties.AfricasTalking(null, "sandbox", null, null)))
                .hasMessageContaining("AFRICASTALKING_API_KEY");
        assertThatThrownBy(() -> new NotificationProperties.Sms(
                        NotificationProperties.SmsProvider.AFRICASTALKING,
                        new NotificationProperties.AfricasTalking("http://evil.example", "u", "k", null)))
                .hasMessageContaining("https://");
        assertThatCode(() -> new NotificationProperties.Sms(
                        NotificationProperties.SmsProvider.AFRICASTALKING,
                        new NotificationProperties.AfricasTalking(null, "sandbox", "key", "SOBOLA")))
                .doesNotThrowAnyException();
    }

    @Test
    void secretsAreNeverPrinted() {
        var africasTalking = new NotificationProperties.AfricasTalking(null, "sandbox", "atsk_secret_value", null);

        assertThat(africasTalking.toString()).doesNotContain("atsk_secret_value");
        assertThat(logOnly.toString()).doesNotContain(KEY);
    }
}
