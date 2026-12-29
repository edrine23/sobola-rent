package com.sobolarent.files;

import static com.sobolarent.identity.IdentityTestClient.PASSWORD;
import static org.assertj.core.api.Assertions.assertThat;

import com.sobolarent.files.application.MaintainFiles;
import com.sobolarent.files.config.FilesProperties;
import com.sobolarent.files.config.FilesSettings;
import com.sobolarent.identity.IdentityTestClient;
import com.sobolarent.identity.IdentityTestClient.Person;
import com.sobolarent.platform.antivirus.DevMalwareScanner;
import com.sobolarent.platform.audit.Actor;
import com.sobolarent.platform.media.TestImages;
import com.sobolarent.platform.settings.Settings;
import com.sobolarent.platform.storage.ObjectStore;
import com.sobolarent.testsupport.AbstractIntegrationTest;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

/** Files end to end: upload, check, store, show, attach, clean up. */
class FilesIntegrationTest extends AbstractIntegrationTest {

    private static final String EICAR = "X5O!P%@AP[4\\PZX54(P^)7CC)7}$EICAR-STANDARD-ANTIVIRUS-TEST-FILE!$H+H*";

    @LocalServerPort
    int port;

    @Autowired
    DevMalwareScanner scanner;

    @Autowired
    ObjectStore store;

    @Autowired
    MaintainFiles maintainFiles;

    @Autowired
    FilesApi filesApi;

    @Autowired
    FilesProperties filesProperties;

    @Autowired
    Settings settings;

    @Autowired
    TransactionTemplate transaction;

    private IdentityTestClient client;
    private RestClient http;
    private Member owner;

    private record Member(UUID id, String token) {}

    @BeforeEach
    void setUp() {
        String address = IdentityTestClient.randomAddress();
        client = new IdentityTestClient(port, address);
        http = RestClient.builder()
                .baseUrl("http://localhost:" + port)
                .defaultHeader("X-Forwarded-For", address)
                .defaultStatusHandler(HttpStatusCode::isError, (request, response) -> {})
                .build();
        owner = member();
    }

    // ----- helpers -----

    private Member member(String... roles) {
        Person person = Person.random();
        UUID id = UUID.fromString(
                client.registered(person).path("user").path("id").asString());
        for (String role : roles) {
            ownerJdbc().update("INSERT INTO sobola_rent.user_role (user_id, role_code) VALUES (?, ?)", id, role);
        }
        String token = client.login(person.email(), PASSWORD)
                .getBody()
                .path("accessToken")
                .asString();
        return new Member(id, token);
    }

    private ResponseEntity<JsonNode> upload(Member who, String purpose, String name, byte[] bytes) {
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("file", new ByteArrayResource(bytes) {
            @Override
            public String getFilename() {
                return name;
            }
        });
        form.add("purpose", purpose);
        return http.post()
                .uri("/api/v1/files")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + who.token())
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(form)
                .retrieve()
                .toEntity(JsonNode.class);
    }

    private JsonNode uploaded(Member who, String purpose, byte[] bytes) {
        ResponseEntity<JsonNode> response = upload(who, purpose, "photo.png", bytes);
        assertThat(response.getStatusCode().value())
                .as(String.valueOf(response.getBody()))
                .isEqualTo(201);
        return response.getBody();
    }

    private ResponseEntity<byte[]> fetch(String link) {
        return http.get().uri(link).retrieve().toEntity(byte[].class);
    }

    private static String text(JsonNode node, String path) {
        JsonNode current = node;
        for (String part : path.split("\\.")) {
            current = current.path(part);
        }
        return current.isMissingNode() || current.isNull() ? null : current.asString();
    }

    private static int status(ResponseEntity<?> response) {
        return response.getStatusCode().value();
    }

    private static String code(ResponseEntity<JsonNode> response) {
        return response.getBody() == null
                ? null
                : response.getBody().path("code").asString();
    }

    private static String codeOf(ResponseEntity<byte[]> response) {
        return new String(response.getBody() == null ? new byte[0] : response.getBody(), StandardCharsets.UTF_8);
    }

    private static byte[] pdf(int size) {
        byte[] bytes = new byte[size];
        ThreadLocalRandom.current().nextBytes(bytes);
        byte[] header = "%PDF-1.7\n".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(header, 0, bytes, 0, header.length);
        return bytes;
    }

    private static String storageKey(UUID id) {
        return ownerJdbc()
                .queryForObject("SELECT storage_key FROM sobola_rent.stored_file WHERE id = ?", String.class, id);
    }

    /** The link signature as documented: HMAC-SHA256 under a key derived from FILE_ENCRYPTION_KEY. */
    private String sign(UUID fileId, String variant, long exp) {
        try {
            byte[] master =
                    Base64.getDecoder().decode(filesProperties.encryptionKey().trim());
            byte[] linkKey = hmac(master, "sobola.files.link-signing.v1".getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder()
                    .withoutPadding()
                    .encodeToString(
                            hmac(linkKey, (fileId + "|" + variant + "|" + exp).getBytes(StandardCharsets.US_ASCII)));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static byte[] hmac(byte[] key, byte[] data) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(data);
    }

    // ----- the happy path -----

    @Test
    void aPhotoIsCheckedStoredAndShownThroughShortLivedLinks() {
        ResponseEntity<JsonNode> response = upload(owner, "PROFILE_PHOTO", "../../me.png", TestImages.png(2400, 1200));
        assertThat(status(response)).isEqualTo(201);
        JsonNode file = response.getBody();
        assertThat(response.getHeaders().getLocation()).hasToString("/api/v1/files/" + text(file, "id"));
        assertThat(text(file, "status")).isEqualTo("READY");
        assertThat(text(file, "contentType")).isEqualTo("image/jpeg");
        assertThat(file.path("width").asInt()).isEqualTo(1600);
        assertThat(file.path("height").asInt()).isEqualTo(800);
        assertThat(text(file, "originalName")).isEqualTo("me.png");
        assertThat(file.path("attached").asBoolean()).isFalse();
        assertThat(text(file, "links.expiresAt")).isNotNull();

        ResponseEntity<byte[]> content = fetch(text(file, "links.url"));
        assertThat(status(content)).isEqualTo(200);
        assertThat(content.getHeaders().getContentType()).hasToString("image/jpeg");
        assertThat(content.getHeaders().getFirst("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(content.getHeaders().getFirst("Content-Security-Policy")).contains("sandbox");
        assertThat(content.getHeaders().getCacheControl()).contains("private");
        assertThat(content.getBody()).startsWith((byte) 0xFF, (byte) 0xD8);
        ResponseEntity<byte[]> thumbnail = fetch(text(file, "links.thumbnailUrl"));
        assertThat(TestImages.read(thumbnail.getBody()).getWidth()).isEqualTo(400);

        // The storage key says nothing about the person.
        assertThat(storageKey(UUID.fromString(text(file, "id"))))
                .startsWith("profile-photo/")
                .doesNotContain(owner.id().toString());
    }

    @Test
    void locationAndOtherMetadataNeverSurviveTheUpload() {
        JsonNode file = uploaded(owner, "LISTING_PHOTO", TestImages.phoneJpeg(800, 400, 6));

        byte[] served = fetch(text(file, "links.url")).getBody();

        assertThat(new String(served, StandardCharsets.ISO_8859_1)).doesNotContain(TestImages.GPS_MARKER);
        assertThat(file.path("width").asInt()).isEqualTo(400); // turned upright
    }

    // ----- links are the permission, so they are checked hard -----

    @Test
    void forgedExpiredOrMissingSignaturesGetNothing() {
        JsonNode file = uploaded(owner, "PROFILE_PHOTO", TestImages.png(100, 100));
        UUID id = UUID.fromString(text(file, "id"));
        String link = text(file, "links.url");

        assertThat(status(fetch(link.replaceAll("sig=[^&]+", "sig=AAAA")))).isEqualTo(404);
        assertThat(status(fetch(link.replace("v=main", "v=thumb")))).isEqualTo(404);
        assertThat(status(fetch("/api/v1/files/" + id + "/content"))).isEqualTo(404);
        long past = Instant.now().minusSeconds(60).getEpochSecond();
        ResponseEntity<byte[]> expired =
                fetch("/api/v1/files/" + id + "/content?v=main&exp=" + past + "&sig=" + sign(id, "main", past));
        assertThat(status(expired)).isEqualTo(403);
        assertThat(codeOf(expired)).contains("FILE_LINK_EXPIRED");
        assertThat(status(fetch("/api/v1/files/" + id + "/content?v=../../etc/passwd")))
                .isEqualTo(404);
    }

    @Test
    void someoneElsesFileDoesNotExistForYou() {
        String id = text(uploaded(owner, "MAINTENANCE_PHOTO", TestImages.png(50, 50)), "id");
        Member stranger = member();

        ResponseEntity<JsonNode> seen = client.get("/api/v1/files/" + id, stranger.token());
        assertThat(status(seen)).isEqualTo(404);
        assertThat(code(seen)).isEqualTo("FILE_NOT_FOUND");
        assertThat(status(client.delete("/api/v1/files/" + id, stranger.token())))
                .isEqualTo(404);
        assertThat(status(client.get("/api/v1/files/" + id, owner.token()))).isEqualTo(200);
        assertThat(status(client.get("/api/v1/files/" + id, null))).isEqualTo(401);
    }

    // ----- what is refused -----

    @Test
    void dangerousOrWrongFilesAreRefused() {
        ResponseEntity<JsonNode> svg = upload(
                owner,
                "PROFILE_PHOTO",
                "logo.svg",
                "<svg xmlns=\"http://www.w3.org/2000/svg\"><script>alert(1)</script></svg>"
                        .getBytes(StandardCharsets.UTF_8));
        assertThat(status(svg)).isEqualTo(415);
        assertThat(code(svg)).isEqualTo("FILE_TYPE_NOT_ALLOWED");
        assertThat(status(upload(
                        owner,
                        "PROFILE_PHOTO",
                        "photo.jpg",
                        "<html><script>alert(1)</script></html>".getBytes(StandardCharsets.UTF_8))))
                .isEqualTo(415);
        // A PDF is a document, not a photo.
        assertThat(status(upload(owner, "PROFILE_PHOTO", "cv.pdf", pdf(1000)))).isEqualTo(415);
        ResponseEntity<JsonNode> empty = upload(owner, "PROFILE_PHOTO", "empty.png", new byte[0]);
        assertThat(status(empty)).isEqualTo(400);
        assertThat(code(empty)).isEqualTo("FILE_EMPTY");
        byte[] huge = new byte[10 * 1024 * 1024 + 1];
        System.arraycopy(TestImages.jpeg(4, 4), 0, huge, 0, 3);
        ResponseEntity<JsonNode> tooLarge = upload(owner, "PROFILE_PHOTO", "huge.jpg", huge);
        assertThat(status(tooLarge)).isEqualTo(413);
        assertThat(code(tooLarge)).isEqualTo("FILE_TOO_LARGE");
        ResponseEntity<JsonNode> overLimit = upload(owner, "KYC_DOCUMENT", "big.pdf", pdf(17 * 1024 * 1024));
        assertThat(status(overLimit)).isEqualTo(413);
        assertThat(code(overLimit)).isEqualTo("PAYLOAD_TOO_LARGE");
        ResponseEntity<JsonNode> bomb = upload(owner, "PROFILE_PHOTO", "bomb.png", TestImages.pngBomb());
        assertThat(status(bomb)).isEqualTo(422);
        assertThat(code(bomb)).isEqualTo("IMAGE_UNREADABLE");
        assertThat(status(upload(owner, "WIZARD_FILE", "x.png", TestImages.png(5, 5))))
                .isEqualTo(400);
    }

    @Test
    void malwareIsRefusedAuditedAndNeverStored() {
        String countSql = "SELECT count(*) FROM sobola_rent.stored_file WHERE owner_user_id = ?";
        long before = ownerJdbc().queryForObject(countSql, Long.class, owner.id());

        ResponseEntity<JsonNode> infected =
                upload(owner, "KYC_DOCUMENT", "id.pdf", ("%PDF-1.7\n" + EICAR).getBytes(StandardCharsets.US_ASCII));
        assertThat(status(infected)).isEqualTo(422);
        assertThat(code(infected)).isEqualTo("FILE_INFECTED");

        assertThat(ownerJdbc().queryForObject(countSql, Long.class, owner.id())).isEqualTo(before);
        assertThat(ownerJdbc()
                        .queryForObject(
                                "SELECT details->>'signature' FROM sobola_rent.audit_log "
                                        + "WHERE action = 'file.upload_infected' AND target_id = ?",
                                String.class,
                                owner.id().toString()))
                .isEqualTo("Eicar-Test-Signature");
    }

    @Test
    void whileTheScannerIsDownAnUploadWaitsUnusableUntilScanned() {
        scanner.setAvailable(false);
        UUID id;
        try {
            ResponseEntity<JsonNode> response = upload(owner, "PROFILE_PHOTO", "p.png", TestImages.png(40, 40));
            assertThat(status(response)).isEqualTo(201);
            assertThat(text(response.getBody(), "status")).isEqualTo("PENDING_SCAN");
            assertThat(response.getBody().path("links").isNull()).isTrue();
            id = UUID.fromString(text(response.getBody(), "id"));
            ResponseEntity<JsonNode> photo =
                    client.put("/api/v1/me/photo", owner.token(), "{\"fileId\":\"" + id + "\"}");
            assertThat(status(photo)).isEqualTo(409);
            assertThat(code(photo)).isEqualTo("FILE_NOT_READY");
            maintainFiles.handle();
            assertThat(ownerJdbc()
                            .queryForObject(
                                    "SELECT status FROM sobola_rent.stored_file WHERE id = ?", String.class, id))
                    .isEqualTo("PENDING_SCAN");
        } finally {
            scanner.setAvailable(true);
        }

        maintainFiles.handle();

        JsonNode view = client.get("/api/v1/files/" + id, owner.token()).getBody();
        assertThat(text(view, "status")).isEqualTo("READY");
        assertThat(text(view, "links.url")).isNotNull();
    }

    @Test
    void aPendingUploadWhoseBytesAreGoneIsDeletedNotRetriedForever() {
        scanner.setAvailable(false);
        UUID id;
        try {
            id = UUID.fromString(text(uploaded(owner, "KYC_DOCUMENT", pdf(2000)), "id"));
        } finally {
            scanner.setAvailable(true);
        }
        store.delete(storageKey(id) + "/main");

        maintainFiles.handle();

        assertThat(ownerJdbc()
                        .queryForObject(
                                "SELECT deleted_at IS NOT NULL FROM sobola_rent.stored_file WHERE id = ?",
                                Boolean.class,
                                id))
                .isTrue();
        assertThat(status(client.get("/api/v1/files/" + id, owner.token()))).isEqualTo(404);
    }

    // ----- sensitive documents -----

    @Test
    void identityDocumentsAreSealedAtRestAndOnlyTheRightStaffMayOpenThem() {
        byte[] document = pdf(5000);
        JsonNode file = uploaded(owner, "KYC_DOCUMENT", document);
        UUID id = UUID.fromString(text(file, "id"));

        byte[] atRest = store.get(storageKey(id) + "/main").orElseThrow();
        assertThat(new String(atRest, 0, 9, StandardCharsets.ISO_8859_1)).doesNotStartWith("%PDF");
        assertThat(fetch(text(file, "links.url")).getBody()).isEqualTo(document);

        Member support = member("SUPPORT_ADMIN"); // user:read, but not file:read-sensitive
        assertThat(status(client.get("/api/v1/files/" + id, support.token()))).isEqualTo(404);
        Member officer = member("VERIFICATION_OFFICER");
        ResponseEntity<JsonNode> opened = client.get("/api/v1/files/" + id, officer.token());
        assertThat(status(opened)).isEqualTo(200);
        assertThat(text(opened.getBody(), "links.url")).isNotNull();
        assertThat(ownerJdbc()
                        .queryForObject(
                                "SELECT count(*) FROM sobola_rent.audit_log WHERE action = 'file.viewed' "
                                        + "AND target_id = ? AND actor_id = ?",
                                Integer.class,
                                id.toString(),
                                officer.id()))
                .isOne();
        // Ordinary photos are open to staff with user:read, without an audit entry per view.
        String photo = text(uploaded(owner, "MAINTENANCE_PHOTO", TestImages.png(30, 30)), "id");
        assertThat(status(client.get("/api/v1/files/" + photo, support.token())))
                .isEqualTo(200);
    }

    // ----- limits -----

    @Test
    void theHourlyLimitAndTheStorageQuotaHold() {
        settings.set(FilesSettings.STORAGE_MB_PER_USER, 10, Actor.system());
        try {
            uploaded(owner, "KYC_DOCUMENT", pdf(6 * 1024 * 1024));
            ResponseEntity<JsonNode> second = upload(owner, "KYC_DOCUMENT", "second.pdf", pdf(6 * 1024 * 1024));
            assertThat(status(second)).isEqualTo(422);
            assertThat(code(second)).isEqualTo("STORAGE_QUOTA_EXCEEDED");
        } finally {
            settings.reset(FilesSettings.STORAGE_MB_PER_USER, Actor.system());
        }
        settings.set(FilesSettings.UPLOADS_PER_USER_PER_HOUR, 2, Actor.system());
        try {
            uploaded(owner, "PROFILE_PHOTO", TestImages.png(10, 10));
            ResponseEntity<JsonNode> third = upload(owner, "PROFILE_PHOTO", "x.png", TestImages.png(10, 10));
            assertThat(status(third)).isEqualTo(429);
            assertThat(code(third)).isEqualTo("UPLOAD_LIMIT");
            assertThat(third.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isNotNull();
        } finally {
            settings.reset(FilesSettings.UPLOADS_PER_USER_PER_HOUR, Actor.system());
        }
    }

    // ----- the profile photo -----

    @Test
    void aMemberSetsReplacesAndRemovesTheirProfilePhoto() {
        String first = text(uploaded(owner, "PROFILE_PHOTO", TestImages.png(64, 64)), "id");
        String second = text(uploaded(owner, "PROFILE_PHOTO", TestImages.png(64, 64)), "id");
        String deletedSql = "SELECT deleted_at IS NOT NULL FROM sobola_rent.stored_file WHERE id = ?::uuid";

        ResponseEntity<JsonNode> set = client.put("/api/v1/me/photo", owner.token(), "{\"fileId\":\"" + first + "\"}");
        assertThat(status(set)).isEqualTo(200);
        assertThat(text(set.getBody(), "url")).contains(first);
        assertThat(text(client.me(owner.token()).getBody(), "photo.thumbnailUrl"))
                .contains(first);
        ResponseEntity<JsonNode> inUse = client.delete("/api/v1/files/" + first, owner.token());
        assertThat(status(inUse)).isEqualTo(409);
        assertThat(code(inUse)).isEqualTo("FILE_IN_USE");

        assertThat(status(client.put("/api/v1/me/photo", owner.token(), "{\"fileId\":\"" + second + "\"}")))
                .isEqualTo(200);
        assertThat(ownerJdbc().queryForObject(deletedSql, Boolean.class, first)).isTrue();

        assertThat(status(client.delete("/api/v1/me/photo", owner.token()))).isEqualTo(204);
        assertThat(client.me(owner.token()).getBody().path("photo").isNull()).isTrue();
        assertThat(ownerJdbc().queryForObject(deletedSql, Boolean.class, second))
                .isTrue();
        assertThat(status(client.delete("/api/v1/me/photo", owner.token()))).isEqualTo(204);
    }

    @Test
    void onlyYourOwnReadyFileOfTheRightPurposeCanBecomeYourPhoto() {
        Member other = member();
        String theirs = text(uploaded(other, "PROFILE_PHOTO", TestImages.png(20, 20)), "id");
        String listing = text(uploaded(owner, "LISTING_PHOTO", TestImages.png(20, 20)), "id");

        ResponseEntity<JsonNode> notMine =
                client.put("/api/v1/me/photo", owner.token(), "{\"fileId\":\"" + theirs + "\"}");
        assertThat(status(notMine)).isEqualTo(404);
        assertThat(code(notMine)).isEqualTo("FILE_NOT_FOUND");
        ResponseEntity<JsonNode> wrongPurpose =
                client.put("/api/v1/me/photo", owner.token(), "{\"fileId\":\"" + listing + "\"}");
        assertThat(status(wrongPurpose)).isEqualTo(422);
        assertThat(code(wrongPurpose)).isEqualTo("FILE_WRONG_PURPOSE");
        assertThat(status(client.put("/api/v1/me/photo", owner.token(), "{}"))).isEqualTo(400);
        assertThat(status(client.put("/api/v1/me/photo", null, "{\"fileId\":\"" + listing + "\"}")))
                .isEqualTo(401);
    }

    // ----- public files -----

    @Test
    void aPublicFileHasPermanentCacheableLinks() {
        UUID id = UUID.fromString(text(uploaded(owner, "LISTING_PHOTO", TestImages.png(80, 80)), "id"));
        transaction.executeWithoutResult(status -> {
            filesApi.attach(id, owner.id(), FilePurpose.LISTING_PHOTO, "LISTING", UUID.randomUUID());
            filesApi.setPublic(id, true);
        });

        JsonNode view = client.get("/api/v1/files/" + id, member().token()).getBody();

        assertThat(text(view, "links.url")).isEqualTo("/api/v1/files/" + id + "/content?v=main");
        ResponseEntity<byte[]> content = fetch(text(view, "links.url"));
        assertThat(status(content)).isEqualTo(200);
        assertThat(content.getHeaders().getCacheControl()).contains("public");
    }

    // ----- lifecycle -----

    @Test
    void forgottenUploadsAreDeletedAndTheirBytesPurged() {
        UUID id = UUID.fromString(text(uploaded(owner, "PROFILE_PHOTO", TestImages.png(30, 30)), "id"));
        String key = storageKey(id);
        assertThat(store.get(key + "/main")).isPresent();
        ownerJdbc()
                .update(
                        "UPDATE sobola_rent.stored_file SET created_at = created_at - interval '25 hours' WHERE id = ?",
                        id);

        maintainFiles.handle();

        assertThat(ownerJdbc()
                        .queryForObject(
                                "SELECT deleted_at IS NOT NULL AND purged_at IS NOT NULL FROM sobola_rent.stored_file "
                                        + "WHERE id = ?",
                                Boolean.class,
                                id))
                .isTrue();
        assertThat(store.get(key + "/main")).isEmpty();
        assertThat(store.get(key + "/thumb")).isEmpty();
        assertThat(status(client.get("/api/v1/files/" + id, owner.token()))).isEqualTo(404);
    }

    @Test
    void theUploaderMayDeleteAnUnusedUpload() {
        String id = text(uploaded(owner, "PROFILE_PHOTO", TestImages.png(30, 30)), "id");

        assertThat(status(client.delete("/api/v1/files/" + id, owner.token()))).isEqualTo(204);

        assertThat(status(client.get("/api/v1/files/" + id, owner.token()))).isEqualTo(404);
    }
}
