package com.sobolarent.notifications.config;

import com.sobolarent.notifications.delivery.AfricasTalkingSmsSender;
import com.sobolarent.notifications.delivery.LogNotificationSender;
import com.sobolarent.notifications.delivery.SmtpEmailSender;
import com.sobolarent.notifications.domain.EmailSender;
import com.sobolarent.notifications.domain.SmsSender;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.mail.javamail.JavaMailSender;
import tools.jackson.databind.json.JsonMapper;

/**
 * Picks the email and SMS senders from {@code app.notifications.email.provider} and {@code
 * app.notifications.sms.provider}.
 *
 * <p>LOG is refused in the prod profile: codes going to a log file instead of to people would lock
 * every member out of verification and password reset.
 */
@Configuration(proxyBeanMethods = false)
public class NotificationSenderConfig {

    /** One shared instance, so tests can read what "was sent" over either channel. */
    @Bean
    LogNotificationSender logNotificationSender() {
        return new LogNotificationSender();
    }

    /**
     * In LOG mode this is a view of the log sender (which implements both ports), so the bean's type
     * is {@link EmailSender} only and injection by type stays unambiguous.
     */
    @Bean
    EmailSender emailSender(
            NotificationProperties properties,
            Environment environment,
            ObjectProvider<JavaMailSender> mailSender,
            LogNotificationSender log) {
        return switch (properties.email().provider()) {
            case LOG -> {
                refuseInProd(environment, "app.notifications.email.provider=LOG");
                yield log::send;
            }
            case SMTP -> {
                JavaMailSender mail = mailSender.getIfAvailable();
                if (mail == null) {
                    throw new IllegalStateException(
                            "app.notifications.email.provider=SMTP needs spring.mail.host (SMTP_HOST)");
                }
                yield new SmtpEmailSender(mail, properties.email().from());
            }
        };
    }

    @Bean
    SmsSender smsSender(
            NotificationProperties properties, Environment environment, JsonMapper json, LogNotificationSender log) {
        return switch (properties.sms().provider()) {
            case LOG -> {
                refuseInProd(environment, "app.notifications.sms.provider=LOG");
                yield log::send;
            }
            case AFRICASTALKING -> new AfricasTalkingSmsSender(properties.sms().africasTalking(), json);
        };
    }

    private static void refuseInProd(Environment environment, String what) {
        if (environment.acceptsProfiles(Profiles.of("prod"))) {
            throw new IllegalStateException(what + ": the log sender must never run in production. "
                    + "Configure SMTP (SMTP_HOST, ...) and Africa's Talking (AFRICASTALKING_*).");
        }
    }
}
