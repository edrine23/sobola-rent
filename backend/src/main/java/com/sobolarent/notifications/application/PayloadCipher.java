package com.sobolarent.notifications.application;

import com.sobolarent.notifications.config.NotificationProperties;
import com.sobolarent.platform.support.AesGcmCipher;
import java.nio.ByteBuffer;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Seals a message's recipient, subject and body (AES-256-GCM) for the time it waits in the outbox.
 * Each payload is bound to its row id, so a payload copied into another row does not decrypt.
 */
@Component
class PayloadCipher {

    /** The readable content of a queued message. {@code subject} is null for SMS. */
    record Content(String to, String subject, String body) {

        /** Never the content: it may hold a one-time code. */
        @Override
        public String toString() {
            return "Content[***]";
        }
    }

    private final AesGcmCipher cipher;
    private final JsonMapper json;

    PayloadCipher(NotificationProperties properties, JsonMapper json) {
        this.cipher = AesGcmCipher.fromBase64(properties.encryptionKey());
        this.json = json;
    }

    byte[] seal(UUID id, Content content) {
        Map<String, String> payload = new LinkedHashMap<>();
        payload.put("to", content.to());
        payload.put("subject", content.subject());
        payload.put("body", content.body());
        return cipher.encrypt(json.writeValueAsBytes(payload), associatedData(id));
    }

    /** @throws IllegalArgumentException if the payload was changed, or sealed with another key or for another row */
    Content open(UUID id, byte[] sealed) {
        JsonNode payload = json.readTree(cipher.decrypt(sealed, associatedData(id)));
        JsonNode subject = payload.path("subject");
        return new Content(
                payload.path("to").asString(),
                subject.isNull() || subject.isMissingNode() ? null : subject.asString(),
                payload.path("body").asString());
    }

    private static byte[] associatedData(UUID id) {
        return ByteBuffer.allocate(16)
                .putLong(id.getMostSignificantBits())
                .putLong(id.getLeastSignificantBits())
                .array();
    }
}
