package com.sobolarent.legal;

import static com.sobolarent.identity.IdentityTestClient.PASSWORD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sobolarent.identity.IdentityTestClient;
import com.sobolarent.identity.IdentityTestClient.Person;
import com.sobolarent.legal.application.PendingAcceptances;
import com.sobolarent.legal.application.SendLegalChangeNotices;
import com.sobolarent.legal.domain.LegalDocument;
import com.sobolarent.notifications.delivery.LogNotificationSender;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.testsupport.AbstractIntegrationTest;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

class LegalIntegrationTest extends AbstractIntegrationTest {

    private static final String TERMS = "/api/v1/legal/terms-of-service";
    private static final String ADMIN_TERMS = "/api/v1/admin/legal/terms-of-service";
    private static final String MY_LEGAL = "/api/v1/me/legal";
    /** Any ordinary member endpoint, to see whether the gate lets a request through. */
    private static final String ORDINARY = "/api/v1/me/identity-verification";

    @LocalServerPort
    int port;

    @Autowired
    LogNotificationSender sender;

    @Autowired
    PendingAcceptances pending;

    @Autowired
    SendLegalChangeNotices notices;

    @Autowired
    LegalApi legalApi;

    @Autowired
    JdbcClient appJdbc;

    @Autowired
    TransactionTemplate transaction;

    private IdentityTestClient client;
    private final JdbcTemplate owner = ownerJdbc();
    private int termsBefore;

    private record Account(UUID id, String email, String token) {}

    @BeforeEach
    void setUp() {
        client = new IdentityTestClient(port);
        termsBefore = owner.queryForObject(
                "SELECT max(version_no) FROM sobola_rent.legal_document WHERE document_type = 'TERMS_OF_SERVICE'",
                Integer.class);
    }

    /** Puts the Terms of Service back exactly as they were, for every test that follows. */
    @AfterEach
    void restoreTerms() {
        withTriggersOff(() -> {
            owner.update("""
                    DELETE FROM sobola_rent.legal_acceptance WHERE document_id IN (
                        SELECT id FROM sobola_rent.legal_document
                         WHERE document_type = 'TERMS_OF_SERVICE' AND (version_no > ? OR status = 'DRAFT'))
                    """, termsBefore);
            owner.update("""
                    DELETE FROM sobola_rent.legal_document
                     WHERE document_type = 'TERMS_OF_SERVICE' AND (version_no > ? OR status = 'DRAFT')
                    """, termsBefore);
            owner.update("""
                    UPDATE sobola_rent.legal_document SET effective_at = published_at
                     WHERE document_type = 'TERMS_OF_SERVICE' AND effective_at > now()
                    """);
        });
        pending.evictAll();
    }

    // ----- helpers -----

    /** Runs {@code work} as the owner with the immutability and append-only triggers off. */
    private void withTriggersOff(Runnable work) {
        owner.execute("ALTER TABLE sobola_rent.legal_document DISABLE TRIGGER legal_document_immutable");
        owner.execute("ALTER TABLE sobola_rent.legal_acceptance DISABLE TRIGGER legal_acceptance_append_only");
        try {
            work.run();
        } finally {
            owner.execute("ALTER TABLE sobola_rent.legal_document ENABLE TRIGGER legal_document_immutable");
            owner.execute("ALTER TABLE sobola_rent.legal_acceptance ENABLE TRIGGER legal_acceptance_append_only");
        }
    }

    /** A signed-in account holding {@code roles} besides MEMBER. */
    private Account member(String... roles) {
        Person person = Person.random();
        JsonNode session = client.registered(person);
        UUID id = UUID.fromString(session.path("user").path("id").asString());
        for (String role : roles) {
            owner.update("INSERT INTO sobola_rent.user_role (user_id, role_code) VALUES (?, ?)", id, role);
        }
        String token = client.login(person.email(), PASSWORD)
                .getBody()
                .path("accessToken")
                .asString();
        return new Account(id, person.email(), token);
    }

    private ResponseEntity<JsonNode> get(Account who, String path) {
        return client.get(path, who == null ? null : who.token());
    }

    private ResponseEntity<JsonNode> post(Account who, String path, String json) {
        return client.post(path, who == null ? null : who.token(), json);
    }

    private void saveDraft(Account staff, String title) {
        ResponseEntity<JsonNode> saved = client.put(ADMIN_TERMS + "/draft", staff.token(), """
                {"title":"%s","body":"## 1. Who we are\\nSobola Rent...","summaryOfChanges":"Clearer refunds"}
                """.formatted(title));
        assertThat(status(saved)).as(String.valueOf(saved.getBody())).isEqualTo(200);
    }

    /** Moves an announced version's date into the past, as if the notice period had passed. */
    private void takeEffectNow(int version) {
        withTriggersOff(() -> owner.update("""
                UPDATE sobola_rent.legal_document SET effective_at = now() - interval '1 minute'
                 WHERE document_type = 'TERMS_OF_SERVICE' AND version_no = ?
                """, version));
        pending.evictAll();
    }

    private long audits(String action) {
        return owner.queryForObject("SELECT count(*) FROM sobola_rent.audit_log WHERE action = ?", Long.class, action);
    }

    private static int status(ResponseEntity<JsonNode> response) {
        return response.getStatusCode().value();
    }

    private static String code(ResponseEntity<JsonNode> response) {
        return response.getBody().path("code").asString();
    }

    private void awaitMessageTo(String to, String fragment) throws InterruptedException {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(10));
        while (Instant.now().isBefore(deadline)) {
            if (sender.sentTo(to).stream().anyMatch(sent -> sent.body().contains(fragment))) {
                return;
            }
            Thread.sleep(25);
        }
        throw new AssertionError("No message to " + to + " containing '" + fragment + "': " + sender.sentTo(to));
    }

    // ----- reading -----

    @Test
    void anyoneReadsTheDocumentInForceAndItsHashProvesTheText() {
        ResponseEntity<JsonNode> current = client.get(TERMS + "/current", null);

        assertThat(status(current)).isEqualTo(200);
        assertThat(current.getHeaders().getCacheControl()).contains("public");
        JsonNode body = current.getBody();
        assertThat(body.path("type").asString()).isEqualTo("TERMS_OF_SERVICE");
        assertThat(body.path("slug").asString()).isEqualTo("terms-of-service");
        assertThat(body.path("contentSha256").asString())
                .isEqualTo(LegalDocument.hash(
                        body.path("title").asString(), body.path("body").asString()));

        ResponseEntity<JsonNode> history = client.get(TERMS + "/versions", null);
        assertThat(status(history)).isEqualTo(200);
        assertThat(history.getBody().get(0).path("version").asInt()).isEqualTo(termsBefore);
        ResponseEntity<JsonNode> one =
                client.get(TERMS + "/versions/" + body.path("version").asInt(), null);
        assertThat(status(one)).isEqualTo(200);
        assertThat(one.getHeaders().getCacheControl()).contains("max-age=86400");

        ResponseEntity<JsonNode> unknown = client.get("/api/v1/legal/house-rules/current", null);
        assertThat(status(unknown)).isEqualTo(404);
        assertThat(code(unknown)).isEqualTo("LEGAL_DOCUMENT_NOT_FOUND");
        assertThat(code(client.get(TERMS + "/versions/999", null))).isEqualTo("LEGAL_DOCUMENT_NOT_FOUND");
    }

    // ----- sign-up -----

    @Test
    void signUpRecordsWhatWasAcceptedAndRefusesAStaleVersion() {
        Person person = Person.random();
        int terms = client.currentVersion("terms-of-service");
        int privacy = client.currentVersion("privacy-notice");

        ResponseEntity<JsonNode> stale = client.post(
                "/api/v1/auth/register", null, IdentityTestClient.registration(person, PASSWORD, terms + 1, privacy));
        assertThat(status(stale)).isEqualTo(409);
        assertThat(code(stale)).isEqualTo("LEGAL_VERSION_OUTDATED");
        assertThat(owner.queryForObject(
                        "SELECT count(*) FROM sobola_rent.user_account WHERE email = ?", Long.class, person.email()))
                .isZero();

        ResponseEntity<JsonNode> missing =
                client.post("/api/v1/auth/register", null, """
                {"firstName":"Jane","lastName":"Akello","email":"%s","phone":"%s","password":"%s"}""".formatted(person.email(), person.phone(), PASSWORD));
        assertThat(status(missing)).isEqualTo(400);
        assertThat(code(missing)).isEqualTo("VALIDATION_FAILED");

        JsonNode session = client.registered(person);
        UUID id = UUID.fromString(session.path("user").path("id").asString());
        Map<String, Object> row = owner.queryForMap("""
                SELECT a.version_no, a.source, a.content_sha256 = d.content_sha256 AS same_text
                  FROM sobola_rent.legal_acceptance a JOIN sobola_rent.legal_document d ON d.id = a.document_id
                 WHERE a.user_id = ? AND a.document_type = 'TERMS_OF_SERVICE'
                """, id);
        assertThat(row)
                .containsEntry("version_no", terms)
                .containsEntry("source", "SIGNUP")
                .containsEntry("same_text", true);

        ResponseEntity<JsonNode> mine =
                client.get(MY_LEGAL, session.path("accessToken").asString());
        assertThat(status(mine)).isEqualTo(200);
        JsonNode termsLine = mine.getBody().path("documents").get(0);
        assertThat(termsLine.path("type").asString()).isEqualTo("TERMS_OF_SERVICE");
        assertThat(termsLine.path("acceptedVersion").asInt()).isEqualTo(terms);
        assertThat(termsLine.path("required").asBoolean()).isFalse();
        assertThat(mine.getBody().path("consents").path("marketingEmail").asBoolean())
                .isFalse();
        assertThat(mine.getBody().path("acceptanceHistory").size()).isEqualTo(2);
        assertThat(status(client.get(MY_LEGAL, null))).isEqualTo(401);
    }

    @Test
    void signUpIsClosedWhileNoTermsAreInForce() {
        withTriggersOff(() -> owner.update("""
                UPDATE sobola_rent.legal_document SET effective_at = now() + interval '1 day'
                 WHERE document_type = 'TERMS_OF_SERVICE' AND status = 'PUBLISHED'
                """));
        Person person = Person.random();

        ResponseEntity<JsonNode> response = client.post(
                "/api/v1/auth/register", null, IdentityTestClient.registration(person, PASSWORD, termsBefore, 1));

        assertThat(status(response)).isEqualTo(503);
        assertThat(code(response)).isEqualTo("LEGAL_TERMS_UNAVAILABLE");
        assertThat(owner.queryForObject(
                        "SELECT count(*) FROM sobola_rent.user_account WHERE email = ?", Long.class, person.email()))
                .isZero();
    }

    // ----- evidence cannot be rewritten -----

    @Test
    void acceptancesConsentsAndPublishedTextCannotBeRewritten() {
        Account member = member();
        client.put("/api/v1/me/consents", member.token(), "{\"marketingSms\":true}");

        assertThatThrownBy(() -> appJdbc.sql("UPDATE legal_acceptance SET version_no = 99 WHERE user_id = ?")
                        .param(member.id())
                        .update())
                .rootCause()
                .hasMessageContaining("permission denied");
        assertThatThrownBy(() -> appJdbc.sql("DELETE FROM consent_record WHERE user_id = ?")
                        .param(member.id())
                        .update())
                .rootCause()
                .hasMessageContaining("permission denied");
        assertThatThrownBy(
                        () -> owner.update("DELETE FROM sobola_rent.legal_acceptance WHERE user_id = ?", member.id()))
                .rootCause()
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> owner.update("""
                        UPDATE sobola_rent.legal_document SET body = 'changed'
                         WHERE document_type = 'TERMS_OF_SERVICE' AND version_no = 1
                        """)).rootCause().hasMessageContaining("cannot be changed");
        assertThatThrownBy(
                        () -> owner.update(
                                "DELETE FROM sobola_rent.legal_document WHERE document_type = 'TERMS_OF_SERVICE' AND version_no = 1"))
                .rootCause()
                .hasMessageContaining("never be deleted");
    }

    // ----- drafting and publishing -----

    @Test
    void onlyLegalManagersDraftAndPublishAndADraftCanBeDiscarded() {
        Account staff = member("PLATFORM_ADMIN");
        Account member = member();
        Account support = member("SUPPORT_ADMIN");

        assertThat(status(client.put(ADMIN_TERMS + "/draft", null, "{\"title\":\"x\",\"body\":\"y\"}")))
                .isEqualTo(401);
        assertThat(code(client.put(ADMIN_TERMS + "/draft", member.token(), "{\"title\":\"x\",\"body\":\"y\"}")))
                .isEqualTo("FORBIDDEN");
        assertThat(status(post(support, ADMIN_TERMS + "/draft/publish", "{}"))).isEqualTo(403);
        assertThat(code(get(staff, ADMIN_TERMS + "/draft"))).isEqualTo("LEGAL_DRAFT_NOT_FOUND");
        assertThat(code(post(staff, ADMIN_TERMS + "/draft/publish", "{}"))).isEqualTo("LEGAL_DRAFT_NOT_FOUND");
        assertThat(status(client.put(ADMIN_TERMS + "/draft", staff.token(), "{\"title\":\" \",\"body\":\"y\"}")))
                .isEqualTo(400);

        saveDraft(staff, "Terms (first try)");
        saveDraft(staff, "Terms (second try)");
        ResponseEntity<JsonNode> draft = get(staff, ADMIN_TERMS + "/draft");
        assertThat(draft.getBody().path("title").asString()).isEqualTo("Terms (second try)");
        assertThat(audits("legal.draft_saved")).isGreaterThanOrEqualTo(2);

        ResponseEntity<JsonNode> past = post(
                staff,
                ADMIN_TERMS + "/draft/publish",
                "{\"material\":false,\"effectiveAt\":\"" + Instant.now().minus(Duration.ofDays(1)) + "\"}");
        assertThat(status(past)).isEqualTo(422);
        assertThat(code(past)).isEqualTo("LEGAL_EFFECTIVE_DATE_IN_PAST");

        assertThat(status(client.delete(ADMIN_TERMS + "/draft", staff.token()))).isEqualTo(204);
        assertThat(code(get(staff, ADMIN_TERMS + "/draft"))).isEqualTo("LEGAL_DRAFT_NOT_FOUND");
        assertThat(audits("legal.draft_discarded")).isPositive();
        assertThat(client.currentVersion("terms-of-service")).isEqualTo(termsBefore);
    }

    @Test
    void aMinorChangeAsksNobodyAgain() {
        Account staff = member("PLATFORM_ADMIN");
        Account member = member();

        saveDraft(staff, "Terms (typo fixes)");
        ResponseEntity<JsonNode> published = post(staff, ADMIN_TERMS + "/draft/publish", "{\"material\":false}");

        assertThat(status(published)).as(String.valueOf(published.getBody())).isEqualTo(201);
        assertThat(published.getBody().path("version").asInt()).isEqualTo(termsBefore + 1);
        assertThat(published.getBody().path("material").asBoolean()).isFalse();
        assertThat(client.currentVersion("terms-of-service")).isEqualTo(termsBefore + 1);
        assertThat(status(get(member, ORDINARY))).isEqualTo(200);
        assertThat(get(member, MY_LEGAL)
                        .getBody()
                        .path("documents")
                        .get(0)
                        .path("required")
                        .asBoolean())
                .isFalse();
        member(); // a sign-up now accepts the new version
    }

    @Test
    void aMaterialChangeIsAnnouncedThenGatesTheApiUntilAccepted() throws Exception {
        Account staff = member("PLATFORM_ADMIN");
        Account member = member();
        int next = termsBefore + 1;

        saveDraft(staff, "Terms v-next");
        ResponseEntity<JsonNode> tooSoon = post(
                staff,
                ADMIN_TERMS + "/draft/publish",
                "{\"material\":true,\"effectiveAt\":\"" + Instant.now().plus(Duration.ofDays(2)) + "\"}");
        assertThat(status(tooSoon)).isEqualTo(422);
        assertThat(code(tooSoon)).isEqualTo("LEGAL_EFFECTIVE_DATE_TOO_SOON");
        ResponseEntity<JsonNode> published = post(staff, ADMIN_TERMS + "/draft/publish", "{\"material\":true}");
        assertThat(status(published)).isEqualTo(201);
        assertThat(Instant.parse(published.getBody().path("effectiveAt").asString()))
                .isAfter(Instant.now().plus(Duration.ofDays(13)));
        assertThat(audits("legal.published")).isPositive();

        // Announced: readable as "upcoming", nobody stopped yet, every member told by email.
        JsonNode current = client.get(TERMS + "/current", null).getBody();
        assertThat(current.path("version").asInt()).isEqualTo(termsBefore);
        assertThat(current.path("upcoming").path("version").asInt()).isEqualTo(next);
        assertThat(current.path("upcoming").path("material").asBoolean()).isTrue();
        assertThat(status(get(member, ORDINARY))).isEqualTo(200);
        notices.handle();
        awaitMessageTo(member.email(), "We are updating our Terms of Service (version " + next + ")");
        assertThat(sender.sentTo(staff.email()).stream()
                        .noneMatch(sent -> sent.body().contains("We are updating our")))
                .as("staff are not members: no notice")
                .isTrue();
        assertThat(owner.queryForObject("""
                        SELECT notices_completed_at IS NOT NULL FROM sobola_rent.legal_document
                         WHERE document_type = 'TERMS_OF_SERVICE' AND version_no = ?
                        """, Boolean.class, next)).isTrue();

        // In force: closed until accepted, except where it can be read and accepted.
        takeEffectNow(next);
        ResponseEntity<JsonNode> blocked = get(member, ORDINARY);
        assertThat(status(blocked)).isEqualTo(403);
        assertThat(code(blocked)).isEqualTo("TERMS_ACCEPTANCE_REQUIRED");
        assertThat(status(client.me(member.token()))).isEqualTo(200);
        assertThat(status(get(member, "/api/v1/me/consents"))).isEqualTo(200);
        assertThat(get(member, MY_LEGAL)
                        .getBody()
                        .path("documents")
                        .get(0)
                        .path("required")
                        .asBoolean())
                .isTrue();
        assertThat(status(client.get(TERMS + "/current", member.token()))).isEqualTo(200);
        assertThat(status(get(staff, "/api/v1/admin/identity-verifications/summary")))
                .as("staff are never stopped")
                .isEqualTo(200);

        ResponseEntity<JsonNode> older = post(
                member,
                "/api/v1/me/legal/acceptances",
                "{\"type\":\"TERMS_OF_SERVICE\",\"version\":" + termsBefore + "}");
        assertThat(status(older)).isEqualTo(409);
        assertThat(code(older)).isEqualTo("LEGAL_VERSION_OUTDATED");
        ResponseEntity<JsonNode> accepted = post(
                member, "/api/v1/me/legal/acceptances", "{\"type\":\"TERMS_OF_SERVICE\",\"version\":" + next + "}");
        assertThat(status(accepted)).isEqualTo(200);
        assertThat(accepted.getBody().path("documents").get(0).path("required").asBoolean())
                .isFalse();
        assertThat(status(post(
                        member,
                        "/api/v1/me/legal/acceptances",
                        "{\"type\":\"TERMS_OF_SERVICE\",\"version\":" + next + "}")))
                .as("safe to repeat")
                .isEqualTo(200);
        assertThat(status(get(member, ORDINARY))).isEqualTo(200);
        assertThat(owner.queryForObject("""
                        SELECT source FROM sobola_rent.legal_acceptance
                         WHERE user_id = ? AND version_no = ? AND document_type = 'TERMS_OF_SERVICE'
                        """, String.class, member.id(), next)).isEqualTo("PROMPT");
    }

    @Test
    void anAnnouncedVersionCanBeAcceptedEarly() {
        Account staff = member("PLATFORM_ADMIN");
        Account member = member();
        saveDraft(staff, "Terms v-next");
        assertThat(status(post(staff, ADMIN_TERMS + "/draft/publish", "{\"material\":true}")))
                .isEqualTo(201);

        ResponseEntity<JsonNode> accepted = post(
                member,
                "/api/v1/me/legal/acceptances",
                "{\"type\":\"TERMS_OF_SERVICE\",\"version\":" + (termsBefore + 1) + "}");
        assertThat(status(accepted)).isEqualTo(200);

        takeEffectNow(termsBefore + 1);
        assertThat(status(get(member, ORDINARY))).isEqualTo(200);
        assertThat(code(post(member, "/api/v1/me/legal/acceptances", "{\"type\":\"TERMS_OF_SERVICE\",\"version\":0}")))
                .isEqualTo("VALIDATION_FAILED");
    }

    // ----- consents -----

    @Test
    void marketingIsOffUntilTurnedOnAndEveryChangeIsKept() {
        Account member = member();
        Account support = member("SUPPORT_ADMIN");

        JsonNode initial = get(member, "/api/v1/me/consents").getBody();
        assertThat(initial.path("marketingEmail").asBoolean()).isFalse();
        assertThat(initial.path("marketingSms").asBoolean()).isFalse();
        assertThat(client.put("/api/v1/me/consents", member.token(), "{\"marketingEmail\":true}")
                        .getBody()
                        .path("marketingEmail")
                        .asBoolean())
                .isTrue();
        client.put("/api/v1/me/consents", member.token(), "{\"marketingEmail\":true}"); // no change, no record
        assertThat(legalApi.mayEmail(member.id())).isTrue();
        assertThat(legalApi.maySms(member.id())).isFalse();
        assertThat(client.put("/api/v1/me/consents", member.token(), "{\"marketingEmail\":false}")
                        .getBody()
                        .path("marketingEmail")
                        .asBoolean())
                .isFalse();
        assertThat(owner.queryForObject("""
                        SELECT count(*) FROM sobola_rent.consent_record
                         WHERE user_id = ? AND consent_type = 'MARKETING_EMAIL'
                        """, Long.class, member.id())).isEqualTo(2);
        assertThat(status(client.put("/api/v1/me/consents", null, "{}"))).isEqualTo(401);

        assertThat(status(get(member, "/api/v1/admin/users/" + member.id() + "/legal")))
                .isEqualTo(403);
        ResponseEntity<JsonNode> records = get(support, "/api/v1/admin/users/" + member.id() + "/legal");
        assertThat(status(records)).isEqualTo(200);
        assertThat(records.getBody().path("consents").size()).isEqualTo(2);
        assertThat(records.getBody().path("acceptances").size()).isEqualTo(2);
        assertThat(audits("legal.records_viewed")).isPositive();
        assertThat(code(get(support, "/api/v1/admin/users/" + UUID.randomUUID() + "/legal")))
                .isEqualTo("USER_NOT_FOUND");
    }

    // ----- what other modules use -----

    @Test
    void otherModulesRecordAndRequireTheLandlordAgreement() {
        Account member = member();
        assertThat(legalApi.hasAccepted(member.id(), LegalDocumentType.LANDLORD_AGREEMENT))
                .isFalse();
        assertThatThrownBy(() -> legalApi.requireAccepted(member.id(), LegalDocumentType.LANDLORD_AGREEMENT))
                .isInstanceOf(ApiException.Forbidden.class)
                .hasMessageContaining("landlord agreement");

        int version = client.currentVersion("landlord-agreement");
        transaction.executeWithoutResult(
                status -> legalApi.record(member.id(), LegalDocumentType.LANDLORD_AGREEMENT, version));
        transaction.executeWithoutResult(
                status -> legalApi.record(member.id(), LegalDocumentType.LANDLORD_AGREEMENT, version)); // idempotent

        assertThat(legalApi.hasAccepted(member.id(), LegalDocumentType.LANDLORD_AGREEMENT))
                .isTrue();
        assertThat(owner.queryForObject("""
                        SELECT count(*) FROM sobola_rent.legal_acceptance
                         WHERE user_id = ? AND document_type = 'LANDLORD_AGREEMENT'
                        """, Long.class, member.id())).isEqualTo(1);
        assertThatThrownBy(() -> transaction.executeWithoutResult(
                        status -> legalApi.record(member.id(), LegalDocumentType.SUBSCRIPTION_TERMS, 99)))
                .isInstanceOf(ApiException.Conflict.class);
    }
}
