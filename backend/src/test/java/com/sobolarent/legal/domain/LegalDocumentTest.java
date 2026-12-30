package com.sobolarent.legal.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sobolarent.legal.LegalDocumentType;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class LegalDocumentTest {

    private static final Instant NOW = Instant.parse("2026-12-30T08:00:00Z");

    private static LegalDocument draft() {
        return LegalDocument.draft(
                UUID.randomUUID(), LegalDocumentType.TERMS_OF_SERVICE, "Terms", "## 1. Who we are", null, NOW);
    }

    @Test
    void versionOneIsAlwaysMaterialAndNeedsNoNotices() {
        LegalDocument document = draft();

        document.publish(1, false, NOW, null, NOW);

        assertThat(document.isMaterial()).isTrue();
        assertThat(document.getNoticesCompletedAt()).isEqualTo(NOW);
        assertThat(document.isInForce(NOW)).isTrue();
    }

    @Test
    void onlyAMaterialChangeAfterVersionOneWaitsForNotices() {
        LegalDocument minor = draft();
        minor.publish(2, false, NOW, null, NOW);
        assertThat(minor.getNoticesCompletedAt()).isEqualTo(NOW);

        LegalDocument material = draft();
        material.publish(2, true, NOW.plus(Duration.ofDays(14)), null, NOW);
        assertThat(material.getNoticesCompletedAt()).isNull();
        assertThat(material.isInForce(NOW)).isFalse();
        assertThat(material.isInForce(NOW.plus(Duration.ofDays(14)))).isTrue();
    }

    @Test
    void theHashCoversTheTitleABlankLineAndTheBody() {
        LegalDocument document = draft();
        document.publish(1, true, NOW, null, NOW);

        assertThat(document.getContentSha256())
                .isEqualTo(LegalDocument.hash("Terms", "## 1. Who we are"))
                .hasSize(64)
                .isNotEqualTo(LegalDocument.hash("Terms ", "## 1. Who we are"));
    }

    @Test
    void aPublishedVersionNeverChanges() {
        LegalDocument document = draft();
        document.publish(1, true, NOW, null, NOW);

        assertThatThrownBy(() -> document.edit("New", "text", null, NOW)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> document.publish(2, true, NOW, null, NOW)).isInstanceOf(IllegalStateException.class);
    }
}
