package com.sobolarent.platform.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sobolarent.platform.validation.PasswordPolicy.Violation;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ValidationRulesTest {

    @Nested
    class UgandaPhones {

        @ParameterizedTest
        @ValueSource(strings = {"+256772123456", "0772123456", "0772 123 456", "+256-701-234567", " 0751234567 "})
        void acceptsUgandanMobiles(String phone) {
            assertThat(PhoneNumbers.isValidUganda(phone)).isTrue();
        }

        @ParameterizedTest
        @ValueSource(
                strings = {
                    "",
                    "0392123456", // fixed line: cannot receive SMS
                    "0412123456", // fixed line
                    "077212345", // too short
                    "07721234567", // too long
                    "+254712345678", // Kenya: foreign numbers are not accepted yet
                    "256772123456", // missing +
                    "0772l23456"
                })
        void refusesEverythingElse(String phone) {
            assertThat(PhoneNumbers.isValidUganda(phone)).isFalse();
        }

        @Test
        void normalisesToThePlus256Form() {
            assertThat(PhoneNumbers.normalizeUganda("0772 123 456")).isEqualTo("+256772123456");
            assertThat(PhoneNumbers.normalizeUganda("+256772123456")).isEqualTo("+256772123456");
            assertThatThrownBy(() -> PhoneNumbers.normalizeUganda("12345"))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    class Nins {

        @Test
        void acceptsFourteenLettersAndDigitsStartingWithTwoLetters() {
            assertThat(NationalIds.isValidNin("CM12345678ABCD")).isTrue();
            assertThat(NationalIds.isValidNin(" cm12345678abcd ")).isTrue();
        }

        @Test
        void refusesOtherShapes() {
            assertThat(NationalIds.isValidNin("CM12345678ABC")).isFalse(); // 13 characters
            assertThat(NationalIds.isValidNin("1M12345678ABCD")).isFalse(); // starts with a digit
            assertThat(NationalIds.isValidNin("CM12345678AB-D")).isFalse();
        }

        @Test
        void normalisesToUpperCase() {
            assertThat(NationalIds.normalizeNin(" cm12345678abcd ")).isEqualTo("CM12345678ABCD");
        }
    }

    @Nested
    class Passwords {

        @Test
        void acceptsALongUncommonPassphrase() {
            assertThat(PasswordPolicy.violations("matooke under the mango tree"))
                    .isEmpty();
        }

        @Test
        void refusesShortPasswords() {
            assertThat(PasswordPolicy.violations("Xy7#kq2!")).containsExactly(Violation.TOO_SHORT);
        }

        @Test
        void refusesRepetitivePasswords() {
            assertThat(PasswordPolicy.violations("abababababab")).contains(Violation.TOO_FEW_DISTINCT_CHARACTERS);
        }

        @Test
        void refusesBlocklistedWordsEvenWithDigitsAndSymbols() {
            assertThat(PasswordPolicy.violations("Kampala@2026!!")).contains(Violation.TOO_COMMON);
            assertThat(PasswordPolicy.violations("Password123456")).contains(Violation.TOO_COMMON);
        }

        @Test
        void refusesPasswordsOver72Bytes() {
            assertThat(PasswordPolicy.violations("correct horse battery staple ".repeat(3)))
                    .contains(Violation.TOO_LONG);
        }

        @Test
        void refusesTheUsersOwnDetails() {
            List<String> details = List.of("Nakato", "nakato.jane@example.com", "+256772123456");
            assertThat(PasswordPolicy.violations("my name is nakato!", details))
                    .contains(Violation.CONTAINS_PERSONAL_DETAIL);
            assertThat(PasswordPolicy.violations("call me on +256772123456", details))
                    .contains(Violation.CONTAINS_PERSONAL_DETAIL);
            assertThat(PasswordPolicy.violations("matooke under the mango tree", details))
                    .isEmpty();
        }

        @Test
        void violationsMapToMessageKeys() {
            assertThat(Violation.TOO_FEW_DISTINCT_CHARACTERS.messageKey())
                    .isEqualTo("validation.password.too-few-distinct-characters");
        }
    }
}
