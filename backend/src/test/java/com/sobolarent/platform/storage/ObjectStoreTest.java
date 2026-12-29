package com.sobolarent.platform.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import software.amazon.awssdk.services.s3.S3Client;

/** Both stores behave the same: put, get, delete (idempotent), and no key escapes its store. */
class ObjectStoreTest {

    private static final byte[] HELLO = "hello".getBytes(StandardCharsets.US_ASCII);

    @TempDir
    Path root;

    private static void behavesLikeAStore(ObjectStore store) {
        store.put("profile-photo/2026/11/abc/main", HELLO, "image/jpeg");

        assertThat(store.get("profile-photo/2026/11/abc/main")).hasValue(HELLO);
        assertThat(store.get("profile-photo/2026/11/missing/main")).isEmpty();
        store.delete("profile-photo/2026/11/abc/main");
        store.delete("profile-photo/2026/11/abc/main");
        assertThat(store.get("profile-photo/2026/11/abc/main")).isEmpty();
    }

    @Test
    void theLocalStoreWorksAndKeepsKeysInsideItsRoot() throws Exception {
        LocalObjectStore store = new LocalObjectStore(root);

        behavesLikeAStore(store);

        for (String evil :
                new String[] {"../outside", "a/../../outside", "/etc/passwd", "A/Upper", "a//b", "a\\b", ""}) {
            assertThatThrownBy(() -> store.put(evil, HELLO, "x")).as(evil).isInstanceOf(IllegalArgumentException.class);
        }
        try (var files = Files.list(root.getParent())) {
            assertThat(files.map(Path::getFileName).map(Path::toString)).doesNotContain("outside");
        }
    }

    @Test
    @Tag("integration")
    void theS3StoreWorksAgainstAnS3CompatibleServer() {
        try (GenericContainer<?> s3mock = new GenericContainer<>("adobe/s3mock:5.2.3")
                .withEnv("COM_ADOBE_TESTING_S3MOCK_STORE_INITIAL_BUCKETS", "sobola-test")
                .withExposedPorts(9090)
                .waitingFor(Wait.forHttp("/").forPort(9090).forStatusCodeMatching(code -> code < 500))) {
            s3mock.start();
            StorageProperties.S3 settings = new StorageProperties.S3(
                    "sobola-test",
                    "af-south-1",
                    "http://" + s3mock.getHost() + ":" + s3mock.getMappedPort(9090),
                    true,
                    "test",
                    "test");
            try (S3Client client = StorageConfig.s3Client(settings)) {
                behavesLikeAStore(new S3ObjectStore(client, "sobola-test"));
            }
        }
    }

    @Test
    void anUnreachableS3IsReportedAsUnavailable() {
        StorageProperties.S3 settings =
                new StorageProperties.S3("sobola-test", "af-south-1", "http://127.0.0.1:1", true, "test", "test");
        try (S3Client client = StorageConfig.s3Client(settings)) {
            S3ObjectStore store = new S3ObjectStore(client, "sobola-test");
            assertThatThrownBy(() -> store.put("a/b", HELLO, "x")).isInstanceOf(StorageUnavailableException.class);
            assertThatThrownBy(() -> store.get("a/b")).isInstanceOf(StorageUnavailableException.class);
        }
    }
}
