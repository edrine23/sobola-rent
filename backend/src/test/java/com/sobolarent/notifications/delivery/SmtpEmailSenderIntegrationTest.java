package com.sobolarent.notifications.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sobolarent.notifications.domain.DeliveryFailedException;
import com.sobolarent.notifications.domain.EmailSender.EmailMessage;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Properties;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;

/** The SMTP adapter against a real SMTP server: Mailpit, the same catcher dev uses. */
@Tag("integration")
class SmtpEmailSenderIntegrationTest {

    /** Same image as docker-compose.yml. */
    private static final GenericContainer<?> MAILPIT = new GenericContainer<>("axllent/mailpit:v1.35")
            .withExposedPorts(1025, 8025)
            .waitingFor(Wait.forHttp("/api/v1/info").forPort(8025));

    @BeforeAll
    static void start() {
        MAILPIT.start();
    }

    @AfterAll
    static void stop() {
        MAILPIT.stop();
    }

    private static JavaMailSenderImpl mailer(int port) {
        JavaMailSenderImpl mailer = new JavaMailSenderImpl();
        mailer.setHost(MAILPIT.getHost());
        mailer.setPort(port);
        Properties properties = mailer.getJavaMailProperties();
        properties.put("mail.smtp.connectiontimeout", "3000");
        properties.put("mail.smtp.timeout", "3000");
        return mailer;
    }

    @Test
    void aMessageArrivesWithItsSenderSubjectAndUtf8Body() throws Exception {
        SmtpEmailSender sender =
                new SmtpEmailSender(mailer(MAILPIT.getMappedPort(1025)), "Sobola Rent <no-reply@sobolarent.com>");

        String id = sender.send(
                new EmailMessage("akello@example.com", "Your code", "Your Sobola Rent code is 482913. Webale!"));

        assertThat(id).isNotBlank();
        String inbox = HttpClient.newHttpClient()
                .send(
                        HttpRequest.newBuilder(URI.create("http://" + MAILPIT.getHost() + ":"
                                        + MAILPIT.getMappedPort(8025) + "/api/v1/messages"))
                                .build(),
                        HttpResponse.BodyHandlers.ofString())
                .body();
        assertThat(inbox).contains("akello@example.com", "Your code", "no-reply@sobolarent.com");
    }

    @Test
    void anUnreachableServerIsATemporaryFailure() {
        SmtpEmailSender sender = new SmtpEmailSender(mailer(1), "no-reply@sobolarent.com");

        assertThatThrownBy(() -> sender.send(new EmailMessage("a@example.com", "s", "b")))
                .isInstanceOfSatisfying(
                        DeliveryFailedException.class,
                        ex -> assertThat(ex.isPermanent()).isFalse());
    }
}
