package com.sobolarent.files.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sobolarent.files.config.FilesProperties;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FileCryptoTest {

    private final FileCrypto crypto =
            new FileCrypto(new FilesProperties(Base64.getEncoder().encodeToString(new byte[32]), null));
    private final UUID file = UUID.randomUUID();

    @Test
    void aSignatureCoversExactlyOneFileVariantAndExpiry() {
        String signature = crypto.sign(file, "main", 1_800_000_000L);

        assertThat(crypto.verify(signature, file, "main", 1_800_000_000L)).isTrue();
        assertThat(crypto.verify(signature, file, "thumb", 1_800_000_000L)).isFalse();
        assertThat(crypto.verify(signature, file, "main", 1_800_000_001L)).isFalse();
        assertThat(crypto.verify(signature, UUID.randomUUID(), "main", 1_800_000_000L))
                .isFalse();
        assertThat(crypto.verify(null, file, "main", 1_800_000_000L)).isFalse();
    }

    @Test
    void sealedBytesOpenOnlyForTheirFileAndVariant() {
        byte[] sealed = crypto.seal("passport".getBytes(StandardCharsets.UTF_8), file, "main");

        assertThat(new String(crypto.open(sealed, file, "main"), StandardCharsets.UTF_8))
                .isEqualTo("passport");
        assertThatThrownBy(() -> crypto.open(sealed, file, "thumb")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> crypto.open(sealed, UUID.randomUUID(), "main"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theKeyIsRequiredAndValidated() {
        assertThatThrownBy(() -> new FilesProperties(null, null)).hasMessageContaining("FILE_ENCRYPTION_KEY");
        assertThat(new FilesProperties(Base64.getEncoder().encodeToString(new byte[32]), null).toString())
                .doesNotContain(Base64.getEncoder().encodeToString(new byte[32]));
    }
}
