package com.sobolarent.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class SobolaIdTest {

    private final Random random = new Random(42);

    @Test
    void generatedIdsHaveTheStoredShapeAndPassTheirOwnCheck() {
        for (int i = 0; i < 1_000; i++) {
            String id = SobolaId.generate(random);
            assertThat(id).matches("SBL-[0-9A-HJKMNP-TV-Z]{4}-[0-9A-HJKMNP-TV-Z]{4}");
            assertThat(SobolaId.isValid(id)).as(id).isTrue();
        }
    }

    @Test
    void idsAreNotSequential() {
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < 1_000; i++) {
            ids.add(SobolaId.generate(random));
        }
        assertThat(ids).hasSize(1_000);
    }

    @Test
    void everySingleMistypedCharacterIsCaught() {
        String id = SobolaId.generate(random);
        String body = id.substring(4, 8) + id.substring(9);
        for (int position = 0; position < body.length(); position++) {
            for (char replacement : SobolaId.ALPHABET.toCharArray()) {
                if (replacement == body.charAt(position)) {
                    continue;
                }
                String typo = body.substring(0, position) + replacement + body.substring(position + 1);
                assertThat(SobolaId.normalize(typo))
                        .as("typo %s of %s", typo, id)
                        .isEmpty();
            }
        }
    }

    @Test
    void mostSwappedNeighboursAreCaught() {
        int swaps = 0;
        int caught = 0;
        for (int i = 0; i < 500; i++) {
            String id = SobolaId.generate(random);
            String body = id.substring(4, 8) + id.substring(9);
            for (int p = 0; p < body.length() - 1; p++) {
                if (body.charAt(p) == body.charAt(p + 1)) {
                    continue;
                }
                String swapped = body.substring(0, p) + body.charAt(p + 1) + body.charAt(p) + body.substring(p + 2);
                swaps++;
                if (SobolaId.normalize(swapped).isEmpty()) {
                    caught++;
                }
            }
        }
        // Luhn mod N misses swaps of a few specific pairs of characters, never single typos.
        assertThat((double) caught / swaps).isGreaterThan(0.95);
    }

    @Test
    void whatPeopleTypeIsReadGenerously() {
        String id = SobolaId.generate(random);
        String body = id.substring(4, 8) + id.substring(9);

        assertThat(SobolaId.normalize(id.toLowerCase(Locale.ROOT))).contains(id);
        assertThat(SobolaId.normalize(body)).contains(id);
        assertThat(SobolaId.normalize(" sbl " + body.substring(0, 4) + " " + body.substring(4) + " "))
                .contains(id);
        assertThat(SobolaId.normalize(id.replace('0', 'O').replace('1', 'I'))).contains(id);
        assertThat(SobolaId.normalize(id.replace('1', 'l'))).contains(id);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"SBL-2026-000001", "SBL-1234-567", "SBL-1234-56789", "SBL-UUUU-UUUU", "hello"})
    void nonIdsAreRejected(String input) {
        assertThat(SobolaId.normalize(input)).isEmpty();
        assertThat(SobolaId.isValid(input)).isFalse();
    }

    @Test
    void isValidWantsTheExactStoredForm() {
        String id = SobolaId.generate(random);

        assertThat(SobolaId.isValid(id.toLowerCase(Locale.ROOT))).isFalse();
        assertThat(SobolaId.isValid(id.replace("-", ""))).isFalse();
    }
}
