package com.sobolarent.notifications.delivery;

import com.sobolarent.notifications.domain.DeliveryFailedException;
import com.sobolarent.notifications.domain.EmailSender;
import jakarta.mail.MessagingException;
import jakarta.mail.SendFailedException;
import jakarta.mail.internet.MimeMessage;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;

/**
 * Email over SMTP: Amazon SES's SMTP endpoint in prod, Mailpit in dev. Plain-text mail on purpose:
 * it renders everywhere, and codes are easy to copy.
 *
 * <p>A recipient the server refuses for good (5xx) is a permanent failure. A connection problem, a
 * 4xx (greylisting, throttling) or bad credentials is retried, the last because an operator can
 * fix it while messages wait.
 */
public class SmtpEmailSender implements EmailSender {

    private final JavaMailSender mailSender;
    private final String from;

    public SmtpEmailSender(JavaMailSender mailSender, String from) {
        this.mailSender = Objects.requireNonNull(mailSender, "mailSender");
        this.from = Objects.requireNonNull(from, "from");
    }

    @Override
    public String send(EmailMessage message) {
        MimeMessage mime = mailSender.createMimeMessage();
        try {
            MimeMessageHelper helper = new MimeMessageHelper(mime, false, StandardCharsets.UTF_8.name());
            helper.setFrom(from);
            helper.setTo(message.to());
            helper.setSubject(message.subject());
            helper.setText(message.body(), false);
        } catch (MessagingException ex) {
            throw DeliveryFailedException.permanent(
                    "The email could not be built: " + ex.getClass().getSimpleName());
        }
        try {
            mailSender.send(mime);
            return mime.getMessageID();
        } catch (MailAuthenticationException ex) {
            throw new DeliveryFailedException(false, "SMTP authentication failed", ex);
        } catch (MailSendException ex) {
            throw classify(ex);
        } catch (MailException | MessagingException ex) {
            throw new DeliveryFailedException(
                    false, "SMTP error: " + ex.getClass().getSimpleName(), ex);
        }
    }

    /**
     * Jakarta Mail sorts refused recipients: "invalid" ones were refused for good (5xx: no such user,
     * bad domain), "valid unsent" ones only for now (4xx: mailbox full, greylisting).
     */
    private static DeliveryFailedException classify(MailSendException ex) {
        for (Exception failure : ex.getFailedMessages().values()) {
            for (Throwable cause = failure; cause != null; cause = nextCause(cause)) {
                if (cause instanceof SendFailedException refused
                        && refused.getInvalidAddresses() != null
                        && refused.getInvalidAddresses().length > 0) {
                    return new DeliveryFailedException(true, "The mail server refused the recipient", ex);
                }
            }
        }
        return new DeliveryFailedException(false, "The mail server did not accept the message", ex);
    }

    private static Throwable nextCause(Throwable cause) {
        if (cause instanceof SendFailedException sendFailed && sendFailed.getNextException() != null) {
            return sendFailed.getNextException();
        }
        return cause.getCause() == cause ? null : cause.getCause();
    }
}
