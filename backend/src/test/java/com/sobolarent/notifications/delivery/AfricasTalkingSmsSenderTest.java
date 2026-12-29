package com.sobolarent.notifications.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sobolarent.notifications.config.NotificationProperties;
import com.sobolarent.notifications.domain.DeliveryFailedException;
import com.sobolarent.notifications.domain.SmsSender.SmsMessage;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** The Africa's Talking adapter against a local stand-in for its API (no network, no account). */
class AfricasTalkingSmsSenderTest {

    private HttpServer server;
    private final AtomicReference<String> requestBody = new AtomicReference<>();
    private final AtomicReference<String> apiKeyHeader = new AtomicReference<>();
    private volatile int status;
    private volatile String response;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/version1/messaging", exchange -> {
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            apiKeyHeader.set(exchange.getRequestHeaders().getFirst("apiKey"));
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private AfricasTalkingSmsSender sender(String senderId) {
        var settings = new NotificationProperties.AfricasTalking(
                "http://127.0.0.1:" + server.getAddress().getPort(), "sandbox", "test-api-key", senderId);
        return new AfricasTalkingSmsSender(settings, JsonMapper.builder().build());
    }

    private void answer(int httpStatus, int recipientStatus, String text) {
        status = httpStatus;
        response = """
                {"SMSMessageData":{"Message":"Sent to 1/1 Total Cost: UGX 35.0000","Recipients":[
                  {"statusCode":%d,"number":"+256772123456","status":"%s","cost":"UGX 35.0000","messageId":"ATXid_abc123"}]}}
                """.formatted(recipientStatus, text);
    }

    private static SmsMessage sms(String text) {
        return new SmsMessage("+256772123456", text);
    }

    @Test
    void anAcceptedMessageReturnsTheProviderIdAndSendsTheRightForm() {
        answer(201, 101, "Success");

        String id = sender("SOBOLA").send(sms("Your code: 123456"));

        assertThat(id).isEqualTo("ATXid_abc123");
        assertThat(apiKeyHeader.get()).isEqualTo("test-api-key");
        String form = URLDecoder.decode(requestBody.get(), StandardCharsets.UTF_8);
        assertThat(form).contains("username=sandbox", "to=+256772123456", "message=Your code: 123456", "from=SOBOLA");
    }

    @Test
    void withoutASenderIdTheSharedOneIsUsed() {
        answer(201, 101, "Success");

        sender(null).send(sms("hi"));

        assertThat(requestBody.get()).doesNotContain("from=");
    }

    @Test
    void anInvalidNumberOrDoNotDisturbIsPermanent() {
        answer(201, 403, "InvalidPhoneNumber");
        assertThatThrownBy(() -> sender(null).send(sms("x")))
                .isInstanceOfSatisfying(
                        DeliveryFailedException.class,
                        ex -> assertThat(ex.isPermanent()).isTrue())
                .hasMessageContaining("InvalidPhoneNumber");

        answer(201, 409, "DoNotDisturbRejection");
        assertThatThrownBy(() -> sender(null).send(sms("x")))
                .isInstanceOfSatisfying(
                        DeliveryFailedException.class,
                        ex -> assertThat(ex.isPermanent()).isTrue());
    }

    @Test
    void aLowBalanceOrGatewayTroubleIsRetried() {
        answer(201, 405, "InsufficientBalance");
        assertThatThrownBy(() -> sender(null).send(sms("x")))
                .isInstanceOfSatisfying(
                        DeliveryFailedException.class,
                        ex -> assertThat(ex.isPermanent()).isFalse());

        answer(500, 0, "x");
        assertThatThrownBy(() -> sender(null).send(sms("x")))
                .isInstanceOfSatisfying(
                        DeliveryFailedException.class,
                        ex -> assertThat(ex.isPermanent()).isFalse())
                .hasMessageContaining("HTTP 500");

        answer(401, 0, "x");
        assertThatThrownBy(() -> sender(null).send(sms("x")))
                .isInstanceOfSatisfying(
                        DeliveryFailedException.class,
                        ex -> assertThat(ex.isPermanent()).isFalse());
    }

    @Test
    void aBadRequestIsPermanentAndAnUnreachableApiIsRetried() {
        answer(400, 0, "x");
        assertThatThrownBy(() -> sender(null).send(sms("x")))
                .isInstanceOfSatisfying(
                        DeliveryFailedException.class,
                        ex -> assertThat(ex.isPermanent()).isTrue());

        AfricasTalkingSmsSender unreachable = sender(null);
        server.stop(0);
        assertThatThrownBy(() -> unreachable.send(sms("x")))
                .isInstanceOfSatisfying(
                        DeliveryFailedException.class,
                        ex -> assertThat(ex.isPermanent()).isFalse());
    }

    @Test
    void anAnswerWithoutRecipientsIsPermanent() {
        status = 201;
        response = "{\"SMSMessageData\":{\"Message\":\"InvalidSenderId\",\"Recipients\":[]}}";

        assertThatThrownBy(() -> sender(null).send(sms("x")))
                .isInstanceOfSatisfying(
                        DeliveryFailedException.class,
                        ex -> assertThat(ex.isPermanent()).isTrue());
    }
}
