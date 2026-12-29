package com.sobolarent.notifications.delivery;

import com.sobolarent.notifications.config.NotificationProperties;
import com.sobolarent.notifications.domain.DeliveryFailedException;
import com.sobolarent.notifications.domain.SmsSender;
import java.time.Duration;
import java.util.Set;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * SMS through Africa's Talking: {@code POST /version1/messaging}, one recipient per call.
 *
 * <p>The provider answers per recipient with a status code; 100-102 mean accepted. Codes no retry
 * can change are permanent: 403 invalid number, 404 unsupported number type, 406 the person
 * blacklisted us, 409 do-not-disturb. Everything else (401 risk hold, 402 sender id, 405 low
 * balance, 5xx gateway trouble) is retried: an operator can fix it while the message waits.
 */
public class AfricasTalkingSmsSender implements SmsSender {

    private static final Set<Integer> ACCEPTED = Set.of(100, 101, 102);
    private static final Set<Integer> PERMANENT = Set.of(403, 404, 406, 409);

    private final RestClient client;
    private final NotificationProperties.AfricasTalking settings;
    private final JsonMapper json;

    public AfricasTalkingSmsSender(NotificationProperties.AfricasTalking settings, JsonMapper json) {
        SimpleClientHttpRequestFactory requests = new SimpleClientHttpRequestFactory();
        requests.setConnectTimeout(Duration.ofSeconds(5));
        requests.setReadTimeout(Duration.ofSeconds(15));
        this.client = RestClient.builder()
                .baseUrl(settings.baseUrl())
                .requestFactory(requests)
                .build();
        this.settings = settings;
        this.json = json;
    }

    @Override
    public String send(SmsMessage message) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("username", settings.username());
        form.add("to", message.to());
        form.add("message", message.text());
        if (settings.senderId() != null) {
            form.add("from", settings.senderId());
        }
        String body;
        try {
            body = client.post()
                    .uri("/version1/messaging")
                    .header("apiKey", settings.apiKey())
                    .header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException ex) {
            int status = ex.getStatusCode().value();
            // 401 is our credentials and 429 a pause (both fixable); any other 4xx means the request is wrong.
            boolean permanent = status >= 400 && status < 500 && status != 401 && status != 429;
            throw new DeliveryFailedException(permanent, "Africa's Talking answered HTTP " + status, ex);
        } catch (ResourceAccessException ex) {
            throw new DeliveryFailedException(false, "Africa's Talking could not be reached", ex);
        }
        return accepted(body);
    }

    private String accepted(String body) {
        JsonNode recipient;
        try {
            recipient = json.readTree(body == null ? "" : body)
                    .path("SMSMessageData")
                    .path("Recipients")
                    .path(0);
        } catch (RuntimeException ex) {
            throw DeliveryFailedException.transientFailure("Africa's Talking gave an unreadable answer");
        }
        if (recipient.isMissingNode()) {
            // No recipient entry at all: the number was rejected before routing (not a phone number).
            throw DeliveryFailedException.permanent("Africa's Talking accepted no recipient");
        }
        int code = recipient.path("statusCode").asInt(-1);
        String status = recipient.path("status").asString("unknown");
        if (ACCEPTED.contains(code)) {
            String id = recipient.path("messageId").asString(null);
            return id == null || id.isBlank() ? null : id;
        }
        throw new DeliveryFailedException(PERMANENT.contains(code), "Africa's Talking: " + status + " (" + code + ")");
    }
}
