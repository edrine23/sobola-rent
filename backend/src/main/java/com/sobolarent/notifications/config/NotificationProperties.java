package com.sobolarent.notifications.config;

import com.sobolarent.platform.support.AesGcmCipher;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code app.notifications.*}, checked at start-up.
 *
 * @param encryptionKey key for queued message content: 32 random bytes, Base64
 *     ({@code NOTIFICATION_ENCRYPTION_KEY})
 * @param batchSize messages claimed per poll
 * @param retention how long delivery metadata is kept after a message finished
 * @param jobs crons of the poller and the maintenance job ({@code -} turns one off)
 */
@ConfigurationProperties(prefix = "app.notifications")
public record NotificationProperties(
        String encryptionKey, Email email, Sms sms, Integer batchSize, Duration retention, Jobs jobs) {

    public enum EmailProvider {
        LOG,
        SMTP
    }

    public enum SmsProvider {
        LOG,
        AFRICASTALKING
    }

    public NotificationProperties {
        try {
            AesGcmCipher.fromBase64(encryptionKey == null ? "" : encryptionKey);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("app.notifications.encryption-key (NOTIFICATION_ENCRYPTION_KEY) must be "
                    + "32 random bytes in Base64. Generate one: openssl rand -base64 32");
        }
        email = email == null ? new Email(null, null) : email;
        sms = sms == null ? new Sms(null, null) : sms;
        batchSize = batchSize == null ? 20 : batchSize;
        if (batchSize < 1 || batchSize > 500) {
            throw new IllegalArgumentException("app.notifications.batch-size must be between 1 and 500");
        }
        retention = retention == null ? Duration.ofDays(90) : retention;
        if (retention.compareTo(Duration.ofDays(7)) < 0) {
            throw new IllegalArgumentException("app.notifications.retention must be at least 7d");
        }
        jobs = jobs == null ? new Jobs(null, null) : jobs;
    }

    @Override
    public String toString() {
        return "NotificationProperties[encryptionKey=***, email=" + email + ", sms=" + sms + ", batchSize=" + batchSize
                + ", retention=" + retention + ", jobs=" + jobs + "]";
    }

    /** @param from the sender, such as {@code Sobola Rent <no-reply@sobolarent.com>} */
    public record Email(EmailProvider provider, String from) {

        public Email {
            provider = provider == null ? EmailProvider.LOG : provider;
            from = from == null || from.isBlank() ? "Sobola Rent <no-reply@sobolarent.com>" : from.trim();
        }
    }

    public record Sms(SmsProvider provider, AfricasTalking africasTalking) {

        public Sms {
            provider = provider == null ? SmsProvider.LOG : provider;
            africasTalking = africasTalking == null ? new AfricasTalking(null, null, null, null) : africasTalking;
            if (provider == SmsProvider.AFRICASTALKING) {
                africasTalking.requireComplete();
            }
        }
    }

    /**
     * @param baseUrl {@code https://api.africastalking.com}, or {@code
     *     https://api.sandbox.africastalking.com} with username {@code sandbox}
     * @param senderId the approved alphanumeric sender ({@code SOBOLA}); empty means the provider's
     *     shared one
     */
    public record AfricasTalking(String baseUrl, String username, String apiKey, String senderId) {

        public AfricasTalking {
            baseUrl = baseUrl == null || baseUrl.isBlank() ? "https://api.africastalking.com" : baseUrl.trim();
            senderId = senderId == null || senderId.isBlank() ? null : senderId.trim();
        }

        void requireComplete() {
            if (username == null || username.isBlank() || apiKey == null || apiKey.isBlank()) {
                throw new IllegalArgumentException("app.notifications.sms.africas-talking needs username and api-key "
                        + "(AFRICASTALKING_USERNAME, AFRICASTALKING_API_KEY)");
            }
            if (!baseUrl.startsWith("https://")
                    && !baseUrl.startsWith("http://localhost")
                    && !baseUrl.startsWith("http://127.0.0.1")) {
                throw new IllegalArgumentException("app.notifications.sms.africas-talking.base-url must be https://");
            }
        }

        @Override
        public String toString() {
            return "AfricasTalking[baseUrl=" + baseUrl + ", username=" + username + ", apiKey=***, senderId=" + senderId
                    + "]";
        }
    }

    /**
     * @param pollCron how often due messages are looked for (every 5 seconds)
     * @param maintenanceCron expiry and history clean-up (every 10 minutes)
     */
    public record Jobs(String pollCron, String maintenanceCron) {

        public Jobs {
            pollCron = pollCron == null || pollCron.isBlank() ? "*/5 * * * * *" : pollCron;
            maintenanceCron = maintenanceCron == null || maintenanceCron.isBlank() ? "0 */10 * * * *" : maintenanceCron;
        }
    }
}
