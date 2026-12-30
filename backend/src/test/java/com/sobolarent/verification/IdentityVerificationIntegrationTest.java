package com.sobolarent.verification;

import static com.sobolarent.identity.IdentityTestClient.PASSWORD;
import static org.assertj.core.api.Assertions.assertThat;

import com.sobolarent.identity.IdentityTestClient;
import com.sobolarent.identity.IdentityTestClient.Person;
import com.sobolarent.notifications.delivery.LogNotificationSender;
import com.sobolarent.platform.audit.Actor;
import com.sobolarent.platform.security.AuthenticatedUserCache;
import com.sobolarent.platform.settings.Settings;
import com.sobolarent.platform.time.BusinessClock;
import com.sobolarent.testsupport.AbstractIntegrationTest;
import com.sobolarent.verification.config.VerificationSettings;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

/** Identity verification end to end: submit, queue, claim, decide, revoke, reveal. */
class IdentityVerificationIntegrationTest extends AbstractIntegrationTest {

    private static final String BASE = "/api/v1/admin/identity-verifications";
    private static final String MINE = "/api/v1/me/identity-verification";
    private static final LocalDate BORN = LocalDate.of(1995, 3, 14);

    @LocalServerPort
    int port;

    @Autowired
    LogNotificationSender sender;

    @Autowired
    AuthenticatedUserCache userCache;

    @Autowired
    VerificationApi verificationApi;

    @Autowired
    Settings settings;

    @Autowired
    BusinessClock clock;

    private IdentityTestClient client;
    private RestClient http;
    private final JdbcTemplate owner = ownerJdbc();

    private record Account(UUID id, String email, String phone, String token) {}

    @BeforeEach
    void setUp() {
        String address = IdentityTestClient.randomAddress();
        client = new IdentityTestClient(port, address);
        http = RestClient.builder()
                .baseUrl("http://localhost:" + port)
                .defaultHeader("X-Forwarded-For", address)
                .defaultStatusHandler(HttpStatusCode::isError, (request, response) -> {})
                .build();
    }

    // ----- helpers -----

    /** A signed-in account with a verified email and phone, holding {@code roles} besides MEMBER. */
    private Account member(String... roles) {
        Person person = Person.random();
        JsonNode session = client.registered(person);
        UUID id = UUID.fromString(session.path("user").path("id").asString());
        owner.update(
                "UPDATE sobola_rent.user_account SET email_verified_at = now(), phone_verified_at = now() WHERE id = ?",
                id);
        for (String role : roles) {
            owner.update("INSERT INTO sobola_rent.user_role (user_id, role_code) VALUES (?, ?)", id, role);
        }
        String token = client.login(person.email(), PASSWORD)
                .getBody()
                .path("accessToken")
                .asString();
        return new Account(
                id, person.email(), session.path("user").path("phone").asString(), token);
    }

    private String upload(Account who) {
        byte[] bytes = new byte[2048];
        ThreadLocalRandom.current().nextBytes(bytes);
        byte[] header = "%PDF-1.7\n".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(header, 0, bytes, 0, header.length);
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("file", new ByteArrayResource(bytes) {
            @Override
            public String getFilename() {
                return "id.pdf";
            }
        });
        form.add("purpose", "KYC_DOCUMENT");
        ResponseEntity<JsonNode> response = http.post()
                .uri("/api/v1/files")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + who.token())
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(form)
                .retrieve()
                .toEntity(JsonNode.class);
        assertThat(response.getStatusCode().value())
                .as(String.valueOf(response.getBody()))
                .isEqualTo(201);
        return response.getBody().path("id").asString();
    }

    static String randomNin() {
        String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
        StringBuilder nin = new StringBuilder("CM");
        for (int i = 0; i < 12; i++) {
            nin.append(alphabet.charAt(ThreadLocalRandom.current().nextInt(alphabet.length())));
        }
        return nin.toString();
    }

    private String body(String nin, LocalDate dateOfBirth, String front, String back, String selfie) {
        return """
                {"nin":"%s","cardNumber":" 012345678 ","surname":"OKELLO","givenNames":"  Jane   Mary ",
                 "dateOfBirth":"%s","frontFileId":"%s","backFileId":"%s","selfieFileId":"%s"}
                """.formatted(nin, dateOfBirth, front, back, selfie);
    }

    private String submission(Account who, String nin, LocalDate dateOfBirth) {
        return body(nin, dateOfBirth, upload(who), upload(who), upload(who));
    }

    private ResponseEntity<JsonNode> submit(Account who, String nin) {
        return client.post(MINE, who.token(), submission(who, nin, BORN));
    }

    /** Submits and returns the verification id. */
    private UUID submitted(Account who, String nin) {
        ResponseEntity<JsonNode> response = submit(who, nin);
        assertThat(response.getStatusCode().value())
                .as(String.valueOf(response.getBody()))
                .isEqualTo(201);
        return UUID.fromString(response.getBody().path("id").asString());
    }

    private ResponseEntity<JsonNode> post(Account who, String path) {
        return client.post(path, who.token(), "{}");
    }

    private ResponseEntity<JsonNode> post(Account who, String path, String json) {
        return client.post(path, who.token(), json);
    }

    private void claimAndApprove(Account officer, UUID id) {
        assertThat(status(post(officer, BASE + "/" + id + "/claim"))).isEqualTo(200);
        assertThat(status(post(officer, BASE + "/" + id + "/approve"))).isEqualTo(200);
    }

    private static int status(ResponseEntity<JsonNode> response) {
        return response.getStatusCode().value();
    }

    private static String code(ResponseEntity<JsonNode> response) {
        return response.getBody().path("code").asString();
    }

    private static String text(ResponseEntity<JsonNode> response, String path) {
        JsonNode node = response.getBody();
        for (String part : path.split("\\.")) {
            node = node.path(part);
        }
        return node.isMissingNode() || node.isNull() ? null : node.asString();
    }

    private long audits(String action, UUID target) {
        return owner.queryForObject(
                "SELECT count(*) FROM sobola_rent.audit_log WHERE action = ? AND target_id = ?",
                Long.class,
                action,
                target.toString());
    }

    /** Messages leave asynchronously after commit: waits briefly for one containing {@code fragment}. */
    private void awaitMessageTo(String to, String fragment) throws InterruptedException {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(5));
        while (Instant.now().isBefore(deadline)) {
            if (sender.sentTo(to).stream().anyMatch(sent -> sent.body().contains(fragment))) {
                return;
            }
            Thread.sleep(25);
        }
        throw new AssertionError("No message to " + to + " containing '" + fragment + "': " + sender.sentTo(to));
    }

    // ----- the happy path -----

    @Test
    void aMemberIsVerifiedEndToEnd() throws Exception {
        Account member = member();
        Account officer = member("VERIFICATION_OFFICER");
        String nin = randomNin();

        ResponseEntity<JsonNode> before = client.get(MINE, member.token());
        assertThat(text(before, "status")).isEqualTo("NOT_STARTED");
        assertThat(before.getBody().path("canSubmit").asBoolean()).isTrue();

        ResponseEntity<JsonNode> mine = submit(member, nin.toLowerCase());
        assertThat(status(mine)).as(String.valueOf(mine.getBody())).isEqualTo(201);
        assertThat(text(mine, "status")).isEqualTo("SUBMITTED");
        assertThat(text(mine, "ninMasked")).isEqualTo(nin.substring(0, 2) + "**********" + nin.substring(12));
        assertThat(text(mine, "cardNumberMasked")).isEqualTo("******678");
        assertThat(text(mine, "givenNames")).isEqualTo("Jane Mary");
        assertThat(mine.getBody().path("canSubmit").asBoolean()).isFalse();
        assertThat(text(mine, "front.url")).isNotNull();
        UUID id = UUID.fromString(text(mine, "id"));

        // Never in clear in the database; no automated check without a provider.
        byte[] sealed = owner.queryForObject(
                "SELECT nin_encrypted FROM sobola_rent.identity_verification WHERE id = ?", byte[].class, id);
        assertThat(new String(sealed, StandardCharsets.ISO_8859_1)).doesNotContain(nin);
        assertThat(owner.queryForObject(
                        "SELECT nin_hash || ' ' || data_match || ' ' || face_match "
                                + "FROM sobola_rent.identity_verification WHERE id = ?",
                        String.class,
                        id))
                .matches("[0-9a-f]{64} NOT_CHECKED NOT_CHECKED");
        assertThat(owner.queryForObject(
                        "SELECT count(*) FROM sobola_rent.stored_file WHERE attached_type = 'IDENTITY_VERIFICATION' "
                                + "AND attached_id = ?",
                        Long.class,
                        id))
                .isEqualTo(3);

        ResponseEntity<JsonNode> summary = client.get(BASE + "/summary", officer.token());
        assertThat(status(summary)).isEqualTo(200);
        assertThat(text(summary, "oldestSubmittedAt")).isNotNull();

        // "next" may hand out older rows left by other tests; claim this one directly.
        ResponseEntity<JsonNode> claimed = post(officer, BASE + "/" + id + "/claim");
        assertThat(status(claimed)).isEqualTo(200);
        assertThat(text(claimed, "status")).isEqualTo("IN_REVIEW");
        assertThat(text(claimed, "claimedBy")).isEqualTo(officer.id().toString());
        assertThat(text(claimed, "applicant.userId")).isEqualTo(member.id().toString());
        assertThat(claimed.getBody().path("ageAtSubmission").isNumber()).isTrue();
        assertThat(text(claimed, "check.dataMatch")).isEqualTo("NOT_CHECKED");
        assertThat(text(claimed, "selfie.url")).isNotNull();
        assertThat(audits("verification.viewed", id)).isEqualTo(1);

        ResponseEntity<JsonNode> approved = post(officer, BASE + "/" + id + "/approve", "{\"note\":\"Card clear\"}");
        assertThat(status(approved)).isEqualTo(200);
        assertThat(text(approved, "status")).isEqualTo("VERIFIED");
        assertThat(text(approved, "decidedBy")).isEqualTo(officer.id().toString());

        // Names adopted, account verified, and the facade agrees.
        ResponseEntity<JsonNode> me = client.me(member.token());
        assertThat(me.getBody().path("identityVerified").asBoolean()).isTrue();
        assertThat(text(me, "firstName")).isEqualTo("Jane Mary");
        assertThat(text(me, "lastName")).isEqualTo("OKELLO");
        assertThat(verificationApi.isVerified(member.id())).isTrue();
        assertThat(verificationApi.verifiedIdentity(member.id()).orElseThrow().dateOfBirth())
                .isEqualTo(BORN);
        ResponseEntity<JsonNode> after = client.get(MINE, member.token());
        assertThat(text(after, "status")).isEqualTo("VERIFIED");
        assertThat(text(after, "note")).isNull();
        assertThat(after.getBody().path("canSubmit").asBoolean()).isFalse();
        assertThat(audits("verification.approved", id)).isEqualTo(1);
        awaitMessageTo(member.email(), "Your identity has been verified");
        awaitMessageTo(member.phone(), "your identity is verified");

        ResponseEntity<JsonNode> again = submit(member, randomNin());
        assertThat(status(again)).isEqualTo(409);
        assertThat(code(again)).isEqualTo("IDENTITY_ALREADY_VERIFIED");
    }

    // ----- who may submit what -----

    @Test
    void submissionsAreRefusedUntilTheRulesAreMet() {
        Person person = Person.random();
        UUID id = UUID.fromString(
                client.registered(person).path("user").path("id").asString());
        String token = client.login(person.email(), PASSWORD)
                .getBody()
                .path("accessToken")
                .asString();
        Account unverified = new Account(id, person.email(), null, token);
        String payload = submission(unverified, randomNin(), LocalDate.of(1990, 1, 1));
        ResponseEntity<JsonNode> noEmail = client.post(MINE, token, payload);
        assertThat(status(noEmail)).isEqualTo(403);
        assertThat(code(noEmail)).isEqualTo("EMAIL_NOT_VERIFIED");
        owner.update("UPDATE sobola_rent.user_account SET email_verified_at = now() WHERE id = ?", id);
        ResponseEntity<JsonNode> noPhone = client.post(MINE, token, payload);
        assertThat(status(noPhone)).isEqualTo(403);
        assertThat(code(noPhone)).isEqualTo("PHONE_NOT_VERIFIED");

        Account member = member();
        ResponseEntity<JsonNode> young = client.post(
                MINE,
                member.token(),
                submission(member, randomNin(), clock.today().minusYears(17)));
        assertThat(status(young)).isEqualTo(422);
        assertThat(code(young)).isEqualTo("UNDERAGE");
        ResponseEntity<JsonNode> future = client.post(
                MINE,
                member.token(),
                submission(member, randomNin(), clock.today().plusDays(1)));
        assertThat(status(future)).isEqualTo(422);
        assertThat(code(future)).isEqualTo("DATE_OF_BIRTH_INVALID");
        assertThat(status(client.post(MINE, member.token(), submission(member, "123", LocalDate.of(1990, 1, 1)))))
                .isEqualTo(400);
        String badCard =
                submission(member, randomNin(), LocalDate.of(1990, 1, 1)).replace("\" 012345678 \"", "\"12345\"");
        ResponseEntity<JsonNode> shortCard = client.post(MINE, member.token(), badCard);
        assertThat(status(shortCard)).isEqualTo(400);
        assertThat(code(shortCard)).isEqualTo("VALIDATION_FAILED");

        String same = upload(member);
        ResponseEntity<JsonNode> twice =
                client.post(MINE, member.token(), body(randomNin(), BORN, same, same, upload(member)));
        assertThat(status(twice)).isEqualTo(422);
        assertThat(code(twice)).isEqualTo("VERIFICATION_FILES_NOT_DISTINCT");

        // Someone else's upload: refused, and nothing is left behind.
        Account other = member();
        ResponseEntity<JsonNode> borrowed = client.post(
                MINE, member.token(), body(randomNin(), BORN, upload(other), upload(member), upload(member)));
        assertThat(status(borrowed)).isEqualTo(404);
        assertThat(code(borrowed)).isEqualTo("FILE_NOT_FOUND");
        assertThat(owner.queryForObject(
                        "SELECT count(*) FROM sobola_rent.identity_verification WHERE user_id = ?",
                        Long.class,
                        member.id()))
                .isZero();

        submitted(member, randomNin());
        ResponseEntity<JsonNode> open = submit(member, randomNin());
        assertThat(status(open)).isEqualTo(409);
        assertThat(code(open)).isEqualTo("VERIFICATION_ALREADY_OPEN");

        Account staff = member("VERIFICATION_OFFICER");
        ResponseEntity<JsonNode> fromStaff = submit(staff, randomNin());
        assertThat(status(fromStaff)).isEqualTo(422);
        assertThat(code(fromStaff)).isEqualTo("STAFF_ACCOUNT_NOT_ELIGIBLE");

        assertThat(status(http.post()
                        .uri(MINE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{}")
                        .retrieve()
                        .toEntity(JsonNode.class)))
                .isEqualTo(401);
    }

    @Test
    void theThirtyDayLimitCountsEverySubmission() {
        Account member = member();
        Account officer = member("VERIFICATION_OFFICER");
        settings.set(VerificationSettings.SUBMISSIONS_PER_30_DAYS, 1, Actor.system());
        try {
            UUID first = submitted(member, randomNin());
            assertThat(status(post(officer, BASE + "/" + first + "/claim"))).isEqualTo(200);
            assertThat(status(post(officer, BASE + "/" + first + "/reject", "{\"reason\":\"BLURRY_DOCUMENT\"}")))
                    .isEqualTo(200);

            ResponseEntity<JsonNode> limited = submit(member, randomNin());
            assertThat(status(limited)).isEqualTo(429);
            assertThat(code(limited)).isEqualTo("VERIFICATION_SUBMISSION_LIMIT");
            assertThat(limited.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isNotNull();
        } finally {
            settings.reset(VerificationSettings.SUBMISSIONS_PER_30_DAYS, Actor.system());
        }
    }

    // ----- claims -----

    @Test
    void oneOfficerAtATimeAndNeverOnTheirOwn() {
        Account member = member();
        Account first = member("VERIFICATION_OFFICER");
        Account second = member("VERIFICATION_OFFICER");
        UUID id = submitted(member, randomNin());

        ResponseEntity<JsonNode> unclaimed = post(second, BASE + "/" + id + "/approve");
        assertThat(status(unclaimed)).isEqualTo(409);
        assertThat(code(unclaimed)).isEqualTo("VERIFICATION_CLAIM_REQUIRED");
        assertThat(status(post(first, BASE + "/" + id + "/claim"))).isEqualTo(200);
        ResponseEntity<JsonNode> taken = post(second, BASE + "/" + id + "/claim");
        assertThat(status(taken)).isEqualTo(409);
        assertThat(code(taken)).isEqualTo("VERIFICATION_CLAIMED_BY_ANOTHER");
        ResponseEntity<JsonNode> notHeld =
                post(second, BASE + "/" + id + "/reject", "{\"reason\":\"BLURRY_DOCUMENT\"}");
        assertThat(status(notHeld)).isEqualTo(409);
        assertThat(code(notHeld)).isEqualTo("VERIFICATION_CLAIM_REQUIRED");

        assertThat(status(client.delete(BASE + "/" + id + "/claim", second.token())))
                .isEqualTo(409);
        assertThat(status(client.delete(BASE + "/" + id + "/claim", first.token())))
                .isEqualTo(204);
        assertThat(status(post(second, BASE + "/" + id + "/claim"))).isEqualTo(200);

        // The claim runs out: anyone may take it over.
        owner.update(
                "UPDATE sobola_rent.identity_verification SET claimed_until = now() - interval '1 minute' WHERE id = ?",
                id);
        assertThat(status(post(first, BASE + "/" + id + "/claim"))).isEqualTo(200);
        assertThat(status(post(second, BASE + "/" + id + "/approve"))).isEqualTo(409);

        // A member who later became an officer still cannot review themself.
        owner.update(
                "INSERT INTO sobola_rent.user_role (user_id, role_code) VALUES (?, 'VERIFICATION_OFFICER')",
                member.id());
        userCache.evict(member.id());
        ResponseEntity<JsonNode> own = post(member, BASE + "/" + id + "/claim");
        assertThat(status(own)).isEqualTo(403);
        assertThat(code(own)).isEqualTo("CANNOT_REVIEW_OWN_VERIFICATION");
    }

    @Test
    void nextHandsOutTheHeldSubmissionFirstAndNeverTheSameOneTwice() {
        Account member = member();
        Account other = member();
        Account officer = member("VERIFICATION_OFFICER");
        Account colleague = member("VERIFICATION_OFFICER");
        UUID id = submitted(member, randomNin());
        submitted(other, randomNin());
        assertThat(status(post(officer, BASE + "/" + id + "/claim"))).isEqualTo(200);

        ResponseEntity<JsonNode> next = post(officer, BASE + "/next");
        assertThat(status(next)).isEqualTo(200);
        assertThat(text(next, "id")).isEqualTo(id.toString());

        // The colleague gets something else (an older row from another test, or the other member's).
        ResponseEntity<JsonNode> colleagues = post(colleague, BASE + "/next");
        assertThat(status(colleagues)).isEqualTo(200);
        assertThat(text(colleagues, "id")).isNotEqualTo(id.toString());
        assertThat(text(colleagues, "claimedBy")).isEqualTo(colleague.id().toString());
    }

    // ----- rejection and resubmission -----

    @Test
    void aRejectionExplainsItselfAndAllowsAnotherTryUnlessBlocked() throws Exception {
        Account member = member();
        Account officer = member("VERIFICATION_OFFICER");
        UUID id = submitted(member, randomNin());
        assertThat(status(post(officer, BASE + "/" + id + "/claim"))).isEqualTo(200);

        ResponseEntity<JsonNode> noNote = post(officer, BASE + "/" + id + "/reject", "{\"reason\":\"OTHER\"}");
        assertThat(status(noNote)).isEqualTo(422);
        assertThat(code(noNote)).isEqualTo("REJECTION_NOTE_REQUIRED");
        assertThat(status(post(officer, BASE + "/" + id + "/reject", "{}"))).isEqualTo(400);
        ResponseEntity<JsonNode> rejected = post(
                officer,
                BASE + "/" + id + "/reject",
                "{\"reason\":\"NAME_MISMATCH\",\"note\":\"Use the names on the card\"}");
        assertThat(status(rejected)).isEqualTo(200);
        assertThat(text(rejected, "status")).isEqualTo("REJECTED");

        ResponseEntity<JsonNode> mine = client.get(MINE, member.token());
        assertThat(text(mine, "status")).isEqualTo("REJECTED");
        assertThat(text(mine, "rejectionReason")).isEqualTo("NAME_MISMATCH");
        assertThat(text(mine, "note")).isEqualTo("Use the names on the card");
        assertThat(mine.getBody().path("canSubmit").asBoolean()).isTrue();
        assertThat(owner.queryForObject("""
                        SELECT count(*) FROM sobola_rent.stored_file f
                          JOIN sobola_rent.identity_verification v
                            ON f.id IN (v.front_file_id, v.back_file_id, v.selfie_file_id)
                         WHERE v.id = ? AND f.retain_until > now() + interval '80 days'
                        """, Long.class, id)).isEqualTo(3);
        awaitMessageTo(member.email(), "The names you typed do not match your ID card.");
        awaitMessageTo(member.email(), "From the reviewer: Use the names on the card");
        awaitMessageTo(member.email(), "submit again from your profile");

        UUID second = submitted(member, randomNin());
        assertThat(status(post(officer, BASE + "/" + second + "/claim"))).isEqualTo(200);
        assertThat(status(post(officer, BASE + "/" + second + "/reject", "{\"reason\":\"SUSPECTED_FRAUD\"}")))
                .isEqualTo(200);

        assertThat(client.get(MINE, member.token()).getBody().path("canSubmit").asBoolean())
                .isFalse();
        ResponseEntity<JsonNode> blocked = submit(member, randomNin());
        assertThat(status(blocked)).isEqualTo(422);
        assertThat(code(blocked)).isEqualTo("VERIFICATION_BLOCKED");
        awaitMessageTo(member.email(), "contact Sobola Rent support to continue");
    }

    // ----- duplicate NINs -----

    @Test
    void aNinVerifiedElsewhereIsFlaggedAndCannotBeApprovedAgain() {
        Account first = member();
        Account copycat = member();
        Account officer = member("VERIFICATION_OFFICER");
        String nin = randomNin();
        claimAndApprove(officer, submitted(first, nin));

        UUID id = submitted(copycat, nin);
        ResponseEntity<JsonNode> list = client.get(BASE + "?size=100&sort=submittedAt,desc", officer.token());
        assertThat(status(list)).isEqualTo(200);
        List<JsonNode> rows = new ArrayList<>();
        list.getBody().path("items").forEach(rows::add);
        assertThat(rows)
                .filteredOn(row -> row.path("id").asString().equals(id.toString()))
                .singleElement()
                .satisfies(row ->
                        assertThat(row.path("possibleDuplicate").asBoolean()).isTrue());

        ResponseEntity<JsonNode> claimed = post(officer, BASE + "/" + id + "/claim");
        assertThat(status(claimed)).isEqualTo(200);
        JsonNode sameNin = claimed.getBody().path("sameNinElsewhere").get(0);
        assertThat(sameNin.path("userId").asString()).isEqualTo(first.id().toString());
        assertThat(sameNin.path("verified").asBoolean()).isTrue();

        ResponseEntity<JsonNode> duplicate = post(officer, BASE + "/" + id + "/approve");
        assertThat(status(duplicate)).isEqualTo(409);
        assertThat(code(duplicate)).isEqualTo("NIN_ALREADY_VERIFIED");
        assertThat(status(post(officer, BASE + "/" + id + "/reject", "{\"reason\":\"DUPLICATE\"}")))
                .isEqualTo(200);
    }

    // ----- revocation -----

    @Test
    void aRevokedIdentityIsNoLongerVerifiedAndNeedsSupport() throws Exception {
        Account member = member();
        Account officer = member("VERIFICATION_OFFICER");
        Account admin = member("PLATFORM_ADMIN");
        UUID id = submitted(member, randomNin());
        claimAndApprove(officer, id);

        assertThat(status(post(officer, BASE + "/" + id + "/revoke", "{\"reason\":\"Forged card\"}")))
                .isEqualTo(403);
        assertThat(status(post(admin, BASE + "/" + id + "/revoke", "{}"))).isEqualTo(400);
        ResponseEntity<JsonNode> revoked = post(admin, BASE + "/" + id + "/revoke", "{\"reason\":\"Forged card\"}");
        assertThat(status(revoked)).isEqualTo(200);
        assertThat(text(revoked, "status")).isEqualTo("REVOKED");
        ResponseEntity<JsonNode> again = post(admin, BASE + "/" + id + "/revoke", "{\"reason\":\"Again\"}");
        assertThat(status(again)).isEqualTo(409);
        assertThat(code(again)).isEqualTo("VERIFICATION_STATUS_CONFLICT");

        assertThat(client.me(member.token()).getBody().path("identityVerified").asBoolean())
                .isFalse();
        assertThat(verificationApi.isVerified(member.id())).isFalse();
        assertThat(audits("verification.revoked", id)).isEqualTo(1);
        assertThat(owner.queryForObject("""
                        SELECT count(*) FROM sobola_rent.stored_file f
                          JOIN sobola_rent.identity_verification v
                            ON f.id IN (v.front_file_id, v.back_file_id, v.selfie_file_id)
                         WHERE v.id = ? AND f.retain_until > now() + interval '700 days'
                        """, Long.class, id)).isEqualTo(3);
        awaitMessageTo(member.email(), "withdrew the verification");
        ResponseEntity<JsonNode> blocked = submit(member, randomNin());
        assertThat(status(blocked)).isEqualTo(422);
        assertThat(code(blocked)).isEqualTo("VERIFICATION_BLOCKED");
    }

    // ----- who sees what -----

    @Test
    void theFullNumbersAndThePhotosAreForTheRightPeopleOnly() {
        Account member = member();
        Account officer = member("VERIFICATION_OFFICER");
        Account admin = member("PLATFORM_ADMIN");
        Account support = member("SUPPORT_ADMIN");
        String nin = randomNin();
        UUID id = submitted(member, nin);

        assertThat(status(client.get(BASE + "/" + id, member.token()))).isEqualTo(403);
        assertThat(status(client.get(BASE + "/" + id, support.token()))).isEqualTo(403);
        assertThat(status(client.get(BASE + "/summary", support.token()))).isEqualTo(403);
        assertThat(status(client.get(BASE + "/" + UUID.randomUUID(), officer.token())))
                .isEqualTo(404);
        assertThat(status(http.get().uri(BASE).retrieve().toEntity(JsonNode.class)))
                .isEqualTo(401);
        assertThat(status(post(admin, BASE + "/" + id + "/nin", "{\"reason\":\"Check\"}")))
                .isEqualTo(403);
        assertThat(status(post(officer, BASE + "/" + id + "/nin", "{}"))).isEqualTo(400);
        ResponseEntity<JsonNode> revealed = post(officer, BASE + "/" + id + "/nin", "{\"reason\":\"Card unreadable\"}");
        assertThat(status(revealed)).isEqualTo(200);
        assertThat(text(revealed, "nin")).isEqualTo(nin);
        assertThat(text(revealed, "cardNumber")).isEqualTo("012345678");
        assertThat(revealed.getHeaders().getCacheControl()).contains("no-store");
        assertThat(audits("verification.nin_revealed", id)).isEqualTo(1);
        assertThat(owner.queryForObject(
                        "SELECT details::text FROM sobola_rent.audit_log "
                                + "WHERE action = 'verification.nin_revealed' AND target_id = ?",
                        String.class,
                        id.toString()))
                .doesNotContain(nin)
                .doesNotContain("012345678")
                .contains("Card unreadable");

        // A platform admin has no file:read-sensitive: the photos open only while they hold the claim.
        ResponseEntity<JsonNode> unclaimed = client.get(BASE + "/" + id, admin.token());
        assertThat(status(unclaimed)).isEqualTo(200);
        assertThat(text(unclaimed, "front")).isNull();
        ResponseEntity<JsonNode> claimed = post(admin, BASE + "/" + id + "/claim");
        assertThat(status(claimed)).isEqualTo(200);
        assertThat(text(claimed, "front.url")).isNotNull();
        assertThat(http.get()
                        .uri(text(claimed, "front.url"))
                        .retrieve()
                        .toEntity(byte[].class)
                        .getStatusCode()
                        .value())
                .isEqualTo(200);
    }
}
