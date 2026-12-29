package com.sobolarent.identity;

import static com.sobolarent.identity.IdentityTestClient.PASSWORD;
import static com.sobolarent.identity.IdentityTestClient.text;
import static com.sobolarent.identity.SentMessages.canonical;
import static com.sobolarent.identity.StaffTestSupport.reason;
import static org.assertj.core.api.Assertions.assertThat;

import com.sobolarent.identity.IdentityTestClient.Person;
import com.sobolarent.identity.StaffTestSupport.Account;
import com.sobolarent.notifications.delivery.LogNotificationSender;
import com.sobolarent.testsupport.AbstractIntegrationTest;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;

/** Staff actions on accounts: view, look up, suspend, reactivate, sign out, release a phone. */
class AdminAccountsIntegrationTest extends AbstractIntegrationTest {

    @LocalServerPort
    int port;

    @Autowired
    LogNotificationSender sender;

    private IdentityTestClient client;
    private StaffTestSupport staff;
    private SentMessages sent;

    @BeforeEach
    void setUp() {
        client = new IdentityTestClient(port);
        staff = new StaffTestSupport(client, sender, ownerJdbc());
        sent = new SentMessages(sender);
    }

    private static int status(ResponseEntity<?> response) {
        return response.getStatusCode().value();
    }

    private static void assertError(ResponseEntity<JsonNode> response, int status, String code) {
        assertThat(response.getStatusCode().value()).isEqualTo(status);
        assertThat(text(response, "code")).isEqualTo(code);
    }

    private static String path(UUID userId, String action) {
        return "/api/v1/admin/users/" + userId + "/" + action;
    }

    private static int audits(String action, UUID targetId) {
        return ownerJdbc()
                .queryForObject(
                        "SELECT count(*) FROM sobola_rent.audit_log WHERE action = ? AND target_id = ?",
                        Integer.class,
                        action,
                        targetId.toString());
    }

    @Test
    void supportSuspendsAMemberWhoIsLockedOutAtOnce() throws InterruptedException {
        Account support = staff.staff("SUPPORT_ADMIN");
        Account member = staff.member();
        Thread.sleep(1_100); // the cut-off spares tokens issued in its own second (JWT times are whole seconds)

        assertThat(status(client.post(path(member.id(), "suspend"), support.accessToken(), reason("Reported fraud"))))
                .isEqualTo(204);

        assertThat(status(client.me(member.accessToken()))).isEqualTo(401);
        assertThat(status(client.refresh(member.refreshToken()))).isEqualTo(401);
        assertError(client.login(member.email(), PASSWORD), 403, "ACCOUNT_SUSPENDED");
        assertThat(ownerJdbc()
                        .queryForObject(
                                "SELECT details->>'reason' FROM sobola_rent.audit_log WHERE action = 'user.suspended' "
                                        + "AND target_id = ?",
                                String.class,
                                member.id().toString()))
                .isEqualTo("Reported fraud");
        assertError(
                client.post(path(member.id(), "suspend"), support.accessToken(), reason("again")),
                409,
                "ACCOUNT_STATUS_CONFLICT");
    }

    @Test
    void onlyRolesWithTheReactivatePermissionCanUndoASuspension() {
        Account support = staff.staff("SUPPORT_ADMIN");
        Account platform = staff.staff("PLATFORM_ADMIN");
        Account member = staff.member();
        client.post(path(member.id(), "suspend"), support.accessToken(), reason("Check documents"));

        assertError(
                client.post(path(member.id(), "reactivate"), support.accessToken(), reason("ok")), 403, "FORBIDDEN");
        assertThat(status(
                        client.post(path(member.id(), "reactivate"), platform.accessToken(), reason("Documents fine"))))
                .isEqualTo(204);
        assertThat(status(client.login(member.email(), PASSWORD))).isEqualTo(200);
        assertError(
                client.post(path(member.id(), "reactivate"), platform.accessToken(), reason("again")),
                409,
                "ACCOUNT_STATUS_CONFLICT");
        assertThat(audits("user.reactivated", member.id())).isOne();
    }

    @Test
    void staffCannotActOnPeersSuperiorsOrThemselves() {
        Account support = staff.staff("SUPPORT_ADMIN");

        assertError(
                client.post(path(staff.staff("SUPPORT_ADMIN").id(), "suspend"), support.accessToken(), reason("x")),
                403,
                "TARGET_NOT_BELOW_YOUR_LEVEL");
        assertError(
                client.post(path(staff.staff("FINANCE_ADMIN").id(), "suspend"), support.accessToken(), reason("x")),
                403,
                "TARGET_NOT_BELOW_YOUR_LEVEL");
        assertError(
                client.post(path(staff.staff("PLATFORM_ADMIN").id(), "suspend"), support.accessToken(), reason("x")),
                403,
                "TARGET_NOT_BELOW_YOUR_LEVEL");
        assertError(
                client.post(path(support.id(), "suspend"), support.accessToken(), reason("x")),
                403,
                "CANNOT_ACT_ON_OWN_ACCOUNT");
        // A case officer (level 30) is below support (level 20).
        assertThat(status(client.post(
                        path(staff.staff("CASE_OFFICER").id(), "suspend"), support.accessToken(), reason("x"))))
                .isEqualTo(204);
    }

    @Test
    void membersHaveNoStaffPermissions() {
        Account member = staff.member();
        Account other = staff.member();

        assertError(client.get("/api/v1/admin/users/" + other.id(), member.accessToken()), 403, "FORBIDDEN");
        assertError(client.post(path(other.id(), "suspend"), member.accessToken(), reason("x")), 403, "FORBIDDEN");
        assertThat(status(client.get("/api/v1/admin/users/" + other.id(), null)))
                .isEqualTo(401);
    }

    @Test
    void unknownAccountsAndMissingReasonsAreRejected() {
        Account platform = staff.staff("PLATFORM_ADMIN");

        assertError(
                client.post(path(UUID.randomUUID(), "suspend"), platform.accessToken(), reason("x")),
                404,
                "USER_NOT_FOUND");
        assertError(
                client.get("/api/v1/admin/users/" + UUID.randomUUID(), platform.accessToken()), 404, "USER_NOT_FOUND");
        assertError(
                client.post(path(staff.member().id(), "suspend"), platform.accessToken(), "{\"reason\":\" \"}"),
                400,
                "VALIDATION_FAILED");
    }

    @Test
    void signingOutEverywhereEndsEverySessionButTheAccountStaysUsable() throws InterruptedException {
        Account support = staff.staff("SUPPORT_ADMIN");
        Account member = staff.member();
        Thread.sleep(1_100);

        assertThat(status(client.delete(path(member.id(), "sessions"), support.accessToken(), reason("Lost phone"))))
                .isEqualTo(204);
        assertThat(status(client.me(member.accessToken()))).isEqualTo(401);
        assertThat(status(client.refresh(member.refreshToken()))).isEqualTo(401);
        assertThat(status(client.login(member.email(), PASSWORD))).isEqualTo(200);
        assertThat(audits("user.sessions_ended", member.id())).isOne();
        assertError(
                client.delete(
                        path(member.id(), "sessions"),
                        staff.staff("FINANCE_ADMIN").accessToken(),
                        reason("x")),
                403,
                "FORBIDDEN");
    }

    @Test
    void staffViewAndFindAccountsInAnySpellingAndEveryLookIsAudited() {
        Account finance = staff.staff("FINANCE_ADMIN");
        Account member = staff.member();
        JsonNode viewed = client.get("/api/v1/admin/users/" + member.id(), finance.accessToken())
                .getBody();
        assertThat(viewed.path("email").asString()).isEqualTo(member.email());
        assertThat(viewed.path("status").asString()).isEqualTo("ACTIVE");
        assertThat(viewed.path("staff").asBoolean()).isFalse();
        assertThat(viewed.path("roles").toString()).isEqualTo("[\"MEMBER\"]");
        assertThat(viewed.toString()).doesNotContain("password").doesNotContain("token");

        String sobolaId = viewed.path("sobolaId").asString();
        String localPhone = "0" + member.phone().substring(4);
        for (String body : List.of(
                "{\"sobolaId\":\"" + sobolaId.replace("-", "").toLowerCase() + "\"}",
                "{\"email\":\"" + member.email().toUpperCase() + "\"}",
                "{\"phone\":\"" + localPhone + "\"}")) {
            ResponseEntity<JsonNode> found = client.post("/api/v1/admin/users/lookup", finance.accessToken(), body);
            assertThat(status(found)).as(body).isEqualTo(200);
            assertThat(text(found, "id")).isEqualTo(member.id().toString());
        }
        assertThat(audits("user.viewed", member.id())).isEqualTo(4);

        assertError(client.post("/api/v1/admin/users/lookup", finance.accessToken(), "{}"), 400, "REQUEST_INVALID");
        assertError(
                client.post(
                        "/api/v1/admin/users/lookup",
                        finance.accessToken(),
                        "{\"email\":\"" + member.email() + "\",\"phone\":\"" + localPhone + "\"}"),
                400,
                "REQUEST_INVALID");
        assertError(
                client.post("/api/v1/admin/users/lookup", finance.accessToken(), "{\"phone\":\"12345\"}"),
                400,
                "REQUEST_INVALID");
        assertError(
                client.post("/api/v1/admin/users/lookup", finance.accessToken(), "{\"email\":\"nobody@example.com\"}"),
                404,
                "USER_NOT_FOUND");
        // A colleague at or above your level is out of reach.
        assertError(
                client.get(
                        "/api/v1/admin/users/" + staff.staff("PLATFORM_ADMIN").id(), finance.accessToken()),
                403,
                "TARGET_NOT_BELOW_YOUR_LEVEL");
    }

    @Test
    void aReleasedNumberLeavesTheAccountWithItsCodesAndCanBeRegisteredAgain() {
        Account support = staff.staff("SUPPORT_ADMIN");
        Person person = Person.random();
        JsonNode session = client.registered(person);
        UUID id = UUID.fromString(session.path("user").path("id").asString());
        String phone = canonical(person.phone());
        sent.next(phone, 0); // the sign-up SMS code is live
        client.post("/api/v1/auth/password/forgot", null, "{\"identifier\":\"" + person.phone() + "\"}");
        sent.next(phone, 1); // so is an SMS reset code

        assertThat(status(client.post(path(id, "release-phone"), support.accessToken(), reason("Number recycled"))))
                .isEqualTo(204);

        assertThat(ownerJdbc()
                        .queryForObject(
                                "SELECT count(*) FROM sobola_rent.verification_code WHERE user_id = ? AND target = ? "
                                        + "AND ended_at IS NULL",
                                Integer.class,
                                id,
                                phone))
                .isZero();
        assertThat(sent.next(person.email(), 1).subject())
                .isEqualTo("Your phone number was removed from your Sobola Rent account");
        assertThat(status(client.refresh(session.path("refreshToken").asString())))
                .isEqualTo(401);
        assertThat(status(client.login(person.phone(), PASSWORD))).isEqualTo(401);
        ResponseEntity<JsonNode> byEmail = client.login(person.email(), PASSWORD);
        assertThat(status(byEmail)).isEqualTo(200);
        assertThat(byEmail.getBody().path("user").path("phone").isNull()).isTrue();

        Person newHolder = Person.random();
        assertThat(status(client.register(
                        new Person(newHolder.firstName(), newHolder.lastName(), newHolder.email(), person.phone()),
                        PASSWORD)))
                .isEqualTo(201);
        assertError(
                client.post(path(id, "release-phone"), support.accessToken(), reason("again")),
                409,
                "NO_PHONE_ON_ACCOUNT");
        assertError(
                client.post(
                        path(id, "release-phone"), staff.staff("FINANCE_ADMIN").accessToken(), reason("x")),
                403,
                "FORBIDDEN");
    }
}
