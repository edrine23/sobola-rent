package com.sobolarent.identity;

import static com.sobolarent.identity.IdentityTestClient.PASSWORD;
import static com.sobolarent.identity.IdentityTestClient.text;
import static com.sobolarent.identity.StaffTestSupport.reason;
import static com.sobolarent.identity.StaffTestSupport.staffEmail;
import static org.assertj.core.api.Assertions.assertThat;

import com.sobolarent.identity.StaffTestSupport.Account;
import com.sobolarent.notifications.delivery.LogNotificationSender;
import com.sobolarent.testsupport.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;

/** Inviting staff, accepting, roles and deactivation. */
class StaffIntegrationTest extends AbstractIntegrationTest {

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

    private static int audits(String action, Object targetId) {
        return ownerJdbc()
                .queryForObject(
                        "SELECT count(*) FROM sobola_rent.audit_log WHERE action = ? AND target_id = ?",
                        Integer.class,
                        action,
                        targetId.toString());
    }

    @Test
    void anInvitedStaffMemberChoosesTheirOwnPasswordThroughTheEmailedLink() {
        Account admin = staff.staff("PLATFORM_ADMIN");
        String email = staffEmail();

        ResponseEntity<JsonNode> invited = staff.invite(admin, email, "SUPPORT_ADMIN");
        assertThat(status(invited)).isEqualTo(201);
        assertThat(text(invited, "status")).isEqualTo("INVITED");
        assertThat(invited.getBody().path("invitationPending").asBoolean()).isTrue();
        assertThat(invited.getBody().path("roles").toString()).isEqualTo("[\"SUPPORT_ADMIN\"]");
        assertThat(invited.getHeaders().getLocation()).hasToString("/api/v1/admin/users/" + text(invited, "id"));
        assertThat(sent.next(email, 0).body())
                .contains("https://app.example.test/staff/invitation#token=")
                .contains("Hello Grace");

        // No password yet: sign-in looks like a wrong password.
        assertThat(status(client.login(email, PASSWORD))).isEqualTo(401);

        String token = staff.invitationToken(email, 0);
        assertThat(status(staff.accept(token, PASSWORD))).isEqualTo(204);
        ResponseEntity<JsonNode> login = client.login(email, PASSWORD);
        assertThat(status(login)).isEqualTo(200);
        JsonNode me = client.me(text(login, "accessToken")).getBody();
        assertThat(me.path("roles").toString()).isEqualTo("[\"SUPPORT_ADMIN\"]");
        assertThat(me.path("emailVerified").asBoolean()).isTrue();
        assertThat(me.path("permissions").toString()).contains("user:suspend");

        // The link works once.
        assertError(staff.accept(token, "another-long-unused-phrase"), 422, "INVITATION_INVALID");
        assertThat(audits("staff.invited", text(invited, "id"))).isOne();
        assertThat(audits("staff.invitation_accepted", text(invited, "id"))).isOne();
    }

    @Test
    void aResentInvitationReplacesTheOldLink() {
        Account admin = staff.staff("PLATFORM_ADMIN");
        String email = staffEmail();
        String id = text(staff.invite(admin, email, "FINANCE_ADMIN"), "id");
        String first = staff.invitationToken(email, 0);

        assertThat(status(client.post("/api/v1/admin/staff/" + id + "/invitation", admin.accessToken(), "{}")))
                .isEqualTo(204);
        String second = staff.invitationToken(email, 1);

        assertError(staff.accept(first, PASSWORD), 422, "INVITATION_INVALID");
        assertThat(status(staff.accept(second, PASSWORD))).isEqualTo(204);
        // Accepted: nothing left to resend.
        assertError(
                client.post("/api/v1/admin/staff/" + id + "/invitation", admin.accessToken(), "{}"),
                409,
                "ACCOUNT_STATUS_CONFLICT");
    }

    @Test
    void anExpiredOrUnknownLinkIsRefusedAndThePasswordRulesApply() {
        Account admin = staff.staff("PLATFORM_ADMIN");
        String email = staffEmail();
        staff.invite(admin, email, "CASE_OFFICER");
        String token = staff.invitationToken(email, 0);

        assertError(staff.accept("x".repeat(43), PASSWORD), 422, "INVITATION_INVALID");
        assertThat(status(staff.accept(token, "short"))).isEqualTo(400);
        assertError(staff.accept(token, "grace-nansubuga-at-sobola"), 422, "PASSWORD_TOO_PERSONAL");

        ownerJdbc()
                .update(
                        "UPDATE sobola_rent.staff_invitation SET created_at = created_at - interval '73 hours', "
                                + "expires_at = expires_at - interval '73 hours' WHERE ended_at IS NULL "
                                + "AND user_id = (SELECT id FROM sobola_rent.user_account WHERE email = ?)",
                        email);
        assertError(staff.accept(token, PASSWORD), 422, "INVITATION_INVALID");
    }

    @Test
    void invitationsFollowTheStaffRules() {
        Account admin = staff.staff("PLATFORM_ADMIN");

        assertError(staff.invite(admin, "grace@example.com", "SUPPORT_ADMIN"), 422, "STAFF_EMAIL_REQUIRED");
        assertError(staff.invite(admin, staffEmail(), "MEMBER"), 422, "ROLE_NOT_STAFF");
        assertError(staff.invite(admin, staffEmail(), "CHIEF_WIZARD"), 422, "ROLE_UNKNOWN");
        assertError(staff.invite(admin, staffEmail(), "PLATFORM_ADMIN"), 403, "ROLE_NOT_BELOW_YOUR_LEVEL");
        assertError(staff.invite(admin, staffEmail(), "SUPER_ADMIN"), 403, "ROLE_NOT_BELOW_YOUR_LEVEL");

        String email = staffEmail();
        assertThat(status(staff.invite(admin, email, "SUPPORT_ADMIN"))).isEqualTo(201);
        assertError(staff.invite(admin, email.toUpperCase(), "SUPPORT_ADMIN"), 409, "EMAIL_ALREADY_REGISTERED");

        assertError(staff.invite(staff.staff("SUPPORT_ADMIN"), staffEmail(), "CASE_OFFICER"), 403, "FORBIDDEN");
        assertError(staff.invite(staff.member(), staffEmail(), "CASE_OFFICER"), 403, "FORBIDDEN");
        assertThat(status(client.post("/api/v1/admin/staff", null, "{}"))).isEqualTo(401);
    }

    @Test
    void aStaffPhoneMustNotBelongToAnotherAccount() {
        Account admin = staff.staff("PLATFORM_ADMIN");
        Account member = staff.member();

        ResponseEntity<JsonNode> response =
                client.post("/api/v1/admin/staff", admin.accessToken(), """
                {"firstName":"Grace","lastName":"Nansubuga","email":"%s","phone":"%s","roles":["CASE_OFFICER"]}""".formatted(staffEmail(), member.phone()));
        assertError(response, 409, "PHONE_ALREADY_REGISTERED");
    }

    @Test
    void roleChangesApplyOnTheNextRequestAndAreAudited() {
        Account admin = staff.staff("PLATFORM_ADMIN");
        Account support = staff.invitedAndAccepted(admin, "SUPPORT_ADMIN");

        ResponseEntity<JsonNode> changed = client.put(
                "/api/v1/admin/staff/" + support.id() + "/roles",
                admin.accessToken(),
                "{\"roles\":[\"FINANCE_ADMIN\",\"CASE_OFFICER\"],\"reason\":\"Covers finance\"}");
        assertThat(status(changed)).isEqualTo(200);
        assertThat(changed.getBody().path("roles").toString()).isEqualTo("[\"CASE_OFFICER\",\"FINANCE_ADMIN\"]");

        JsonNode me = client.me(support.accessToken()).getBody();
        assertThat(me.path("roles").toString()).isEqualTo("[\"CASE_OFFICER\",\"FINANCE_ADMIN\"]");
        assertThat(me.path("permissions").toString()).doesNotContain("user:suspend");
        assertThat(audits("staff.roles_changed", support.id())).isOne();
    }

    @Test
    void roleChangesFollowTheHierarchy() {
        Account admin = staff.staff("PLATFORM_ADMIN");
        Account support = staff.invitedAndAccepted(admin, "SUPPORT_ADMIN");
        String path = "/api/v1/admin/staff/" + support.id() + "/roles";

        assertError(
                client.put(path, admin.accessToken(), "{\"roles\":[\"PLATFORM_ADMIN\"],\"reason\":\"x\"}"),
                403,
                "ROLE_NOT_BELOW_YOUR_LEVEL");
        assertError(
                client.put(path, support.accessToken(), "{\"roles\":[\"CASE_OFFICER\"],\"reason\":\"x\"}"),
                403,
                "FORBIDDEN");
        assertError(
                client.put(
                        "/api/v1/admin/staff/" + staff.member().id() + "/roles",
                        admin.accessToken(),
                        "{\"roles\":[\"CASE_OFFICER\"],\"reason\":\"x\"}"),
                422,
                "NOT_A_STAFF_ACCOUNT");
        assertError(
                client.put(
                        "/api/v1/admin/staff/" + admin.id() + "/roles",
                        admin.accessToken(),
                        "{\"roles\":[\"CASE_OFFICER\"],\"reason\":\"x\"}"),
                403,
                "CANNOT_ACT_ON_OWN_ACCOUNT");
        assertError(
                client.put(
                        "/api/v1/admin/staff/" + staff.staff("PLATFORM_ADMIN").id() + "/roles",
                        admin.accessToken(),
                        "{\"roles\":[\"CASE_OFFICER\"],\"reason\":\"x\"}"),
                403,
                "TARGET_NOT_BELOW_YOUR_LEVEL");
        assertThat(status(client.put(path, admin.accessToken(), "{\"roles\":[],\"reason\":\"x\"}")))
                .isEqualTo(400);
    }

    @Test
    void deactivationIsPermanentAndEndsEverySession() {
        Account admin = staff.staff("PLATFORM_ADMIN");
        Account support = staff.invitedAndAccepted(admin, "SUPPORT_ADMIN");
        String path = "/api/v1/admin/staff/" + support.id() + "/deactivate";

        assertThat(status(client.post(path, admin.accessToken(), "{}"))).isEqualTo(400); // a reason is required
        assertThat(status(client.post(path, admin.accessToken(), reason("Left the company"))))
                .isEqualTo(204);

        assertThat(status(client.refresh(support.refreshToken()))).isEqualTo(401);
        assertError(client.login(support.email(), PASSWORD), 403, "ACCOUNT_DEACTIVATED");
        assertError(client.post(path, admin.accessToken(), reason("again")), 409, "ACCOUNT_STATUS_CONFLICT");
        assertThat(audits("staff.deactivated", support.id())).isOne();
    }

    @Test
    void deactivatingAnInvitedAccountKillsItsLink() {
        Account admin = staff.staff("PLATFORM_ADMIN");
        String email = staffEmail();
        String id = text(staff.invite(admin, email, "CASE_OFFICER"), "id");
        String token = staff.invitationToken(email, 0);

        assertThat(status(client.post(
                        "/api/v1/admin/staff/" + id + "/deactivate", admin.accessToken(), reason("Hired by mistake"))))
                .isEqualTo(204);
        assertError(staff.accept(token, PASSWORD), 422, "INVITATION_INVALID");
    }

    @Test
    void staffKeepAnOrganisationAddressAndMayHaveNoPhone() {
        Account admin = staff.staff("PLATFORM_ADMIN");
        Account support = staff.invitedAndAccepted(admin, "SUPPORT_ADMIN");

        assertError(
                client.post(
                        "/api/v1/me/email",
                        support.accessToken(),
                        "{\"password\":\"%s\",\"newEmail\":\"grace.personal@example.com\"}".formatted(PASSWORD)),
                422,
                "STAFF_EMAIL_REQUIRED");
        assertError(
                client.post("/api/v1/me/verification/phone", support.accessToken(), "{}"), 409, "NO_PHONE_ON_ACCOUNT");
    }

    @Test
    void theStaffListShowsPendingInvitations() {
        Account admin = staff.staff("PLATFORM_ADMIN");
        String email = staffEmail();
        staff.invite(admin, email, "VERIFICATION_OFFICER");

        ResponseEntity<JsonNode> page =
                client.get("/api/v1/admin/staff?size=100&sort=createdAt,desc", admin.accessToken());
        assertThat(status(page)).isEqualTo(200);
        JsonNode invited = null;
        for (JsonNode item : page.getBody().path("items")) {
            if (email.equals(item.path("email").asString())) {
                invited = item;
            }
        }
        assertThat(invited).isNotNull();
        assertThat(invited.path("invitationPending").asBoolean()).isTrue();
        assertThat(invited.path("staff").asBoolean()).isTrue();
        assertError(client.get("/api/v1/admin/staff?sort=phone", admin.accessToken()), 400, "REQUEST_INVALID");
        assertError(client.get("/api/v1/admin/staff", staff.member().accessToken()), 403, "FORBIDDEN");
    }
}
