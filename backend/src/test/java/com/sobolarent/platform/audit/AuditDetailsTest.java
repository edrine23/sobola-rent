package com.sobolarent.platform.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AuditDetailsTest {

    @Test
    void redactsSensitiveKeysAtAnyDepth() {
        Map<String, Object> clean = AuditDetails.sanitize(Map.of(
                "newPassword", "hunter2hunter2",
                "refresh_token", "abc",
                "nin", "CM12345678ABCD",
                "applicantNationalId", "CM12345678ABCD",
                "nested", Map.of("apiKey", "k", "plan", "GOLD")));

        assertThat(clean)
                .containsEntry("newPassword", AuditDetails.REDACTED)
                .containsEntry("refresh_token", AuditDetails.REDACTED)
                .containsEntry("nin", AuditDetails.REDACTED)
                .containsEntry("applicantNationalId", AuditDetails.REDACTED)
                .containsEntry("nested", Map.of("apiKey", AuditDetails.REDACTED, "plan", "GOLD"));
    }

    @Test
    void keepsOrdinaryKeysThatOnlyLookSimilar() {
        assertThat(AuditDetails.isSensitiveKey("planName")).isFalse();
        assertThat(AuditDetails.isSensitiveKey("tokenCount")).isTrue(); // contains "token": redact to be safe
        assertThat(AuditDetails.isSensitiveKey("pinned")).isFalse();
    }

    @Test
    void cutsLongTextAndDeepNesting() {
        Map<String, Object> clean = AuditDetails.sanitize(Map.of(
                "note", "x".repeat(600),
                "deep", Map.of("a", Map.of("b", Map.of("c", Map.of("d", Map.of("e", "too deep")))))));

        assertThat((String) clean.get("note")).hasSize(503).endsWith("...");
        assertThat(clean.toString()).contains(AuditDetails.TRUNCATED).doesNotContain("too deep");
    }

    @Test
    void keepsNumbersBooleansAndLists() {
        assertThat(AuditDetails.sanitize(Map.of("count", 3, "active", true, "ids", List.of("a", "b"))))
                .containsEntry("count", 3)
                .containsEntry("active", true)
                .containsEntry("ids", List.of("a", "b"));
    }

    @Test
    void actorsAreAUserWithAnIdOrTheSystemWithout() {
        UUID id = UUID.randomUUID();
        assertThat(Actor.user(id).id()).isEqualTo(id);
        assertThat(Actor.system().id()).isNull();
        assertThatThrownBy(() -> new Actor(Actor.Type.USER, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Actor(Actor.Type.SYSTEM, id)).isInstanceOf(IllegalArgumentException.class);
    }
}
