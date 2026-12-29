package com.sobolarent.notifications;

import static com.sobolarent.identity.IdentityTestClient.PASSWORD;
import static com.sobolarent.identity.IdentityTestClient.text;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.sobolarent.identity.IdentityTestClient;
import com.sobolarent.identity.IdentityTestClient.Person;
import com.sobolarent.notifications.application.ListUserMessages;
import com.sobolarent.testsupport.AbstractIntegrationTest;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

/** GET /admin/users/{id}/messages: support sees how delivery went, never what was said. */
class AdminUserMessagesIntegrationTest extends AbstractIntegrationTest {

    @LocalServerPort
    int port;

    @Autowired
    NotificationsApi notifications;

    @Autowired
    JdbcTemplate jdbc;

    IdentityTestClient client;

    @BeforeEach
    void setUp() {
        client = new IdentityTestClient(port);
    }

    private record Account(UUID id, String email, String phone) {}

    /** Sign-up queues two messages of its own: the first email and SMS verification codes. */
    private static final int SIGN_UP_MESSAGES = 2;

    private Account register() {
        Person person = Person.random();
        JsonNode session = client.registered(person);
        return new Account(
                UUID.fromString(session.path("user").path("id").asString()),
                person.email(),
                session.path("user").path("phone").asString());
    }

    /** A new account holding {@code role}, signed in; the role is granted before the first token is used. */
    private String tokenFor(Account account, String role) {
        ownerJdbc().update("INSERT INTO sobola_rent.user_role (user_id, role_code) VALUES (?, ?)", account.id(), role);
        return text(client.login(account.email(), PASSWORD), "accessToken");
    }

    private static String path(UUID userId) {
        return "/api/v1/admin/users/" + userId + "/messages";
    }

    private void sendTo(Account account, String argument) {
        UUID id = notifications.send(OutboundMessage.email(
                account.email(),
                "test.message",
                MessagePriority.CRITICAL,
                Duration.ofMinutes(15),
                account.id(),
                argument));
        await().atMost(Duration.ofSeconds(5))
                .until(() -> jdbc.queryForObject("SELECT status FROM outbound_message WHERE id = ?", String.class, id)
                        .equals("SENT"));
    }

    private static void assertCode(ResponseEntity<JsonNode> response, int status, String code) {
        assertThat(response.getStatusCode().value()).isEqualTo(status);
        assertThat(response.getBody().path("code").asString()).isEqualTo(code);
    }

    @Test
    void supportSeesTheMetadataNewestFirstButNeverTheContent() {
        Account member = register();
        sendTo(member, "first-482913");
        sendTo(member, "second-771204");
        Account support = register();
        String token = tokenFor(support, "SUPPORT_ADMIN");

        ResponseEntity<JsonNode> response = client.get(path(member.id()), token);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        JsonNode body = response.getBody();
        assertThat(body.path("totalElements").asLong()).isEqualTo(SIGN_UP_MESSAGES + 2);
        assertThat(body.path("page").asInt()).isZero();
        JsonNode newest = body.path("items").path(0);
        assertThat(newest.path("type").asString()).isEqualTo("test.message");
        assertThat(newest.path("channel").asString()).isEqualTo("EMAIL");
        assertThat(newest.path("priority").asString()).isEqualTo("CRITICAL");
        assertThat(newest.path("status").asString()).isEqualTo("SENT");
        assertThat(newest.path("attempts").asInt()).isOne();
        assertThat(newest.path("finishedAt").isNull()).isFalse();
        assertThat(newest.path("nextAttemptAt").isNull()).isTrue();
        assertThat(newest.path("recipient").asString()).isEqualTo("j***@example.com");
        String raw = body.toString();
        assertThat(raw).doesNotContain("482913").doesNotContain("771204").doesNotContain(member.email());
        // Every look is audited.
        assertThat(jdbc.queryForObject(
                        "SELECT count(*) FROM audit_log WHERE action = ? AND target_id = ? AND actor_id = ?",
                        Integer.class,
                        ListUserMessages.AUDIT_ACTION,
                        member.id().toString(),
                        support.id()))
                .isOne();
    }

    @Test
    void pagesAndOldestFirstOnRequest() {
        Account member = register();
        sendTo(member, "one");
        sendTo(member, "two");
        sendTo(member, "three");
        String token = tokenFor(register(), "PLATFORM_ADMIN");

        JsonNode page = client.get(path(member.id()) + "?size=2&sort=createdAt,asc", token)
                .getBody();

        assertThat(page.path("items").size()).isEqualTo(2);
        assertThat(page.path("totalElements").asLong()).isEqualTo(SIGN_UP_MESSAGES + 3);
        assertThat(page.path("totalPages").asInt()).isEqualTo(3);
        assertThat(page.path("hasNext").asBoolean()).isTrue();
        String first = page.path("items").path(0).path("createdAt").asString();
        String second = page.path("items").path(1).path("createdAt").asString();
        assertThat(first.compareTo(second)).isLessThanOrEqualTo(0);
        assertCode(client.get(path(member.id()) + "?sort=type", token), 400, "REQUEST_INVALID");
    }

    @Test
    void aNewMemberHasOnlyTheSignUpCodes() {
        Account member = register();
        String token = tokenFor(register(), "SUPPORT_ADMIN");

        JsonNode page = client.get(path(member.id()), token).getBody();

        assertThat(page.path("totalElements").asLong()).isEqualTo(SIGN_UP_MESSAGES);
        assertThat(page.path("items").findValuesAsString("type")).containsOnly("identity.verification_code");
        assertThat(page.path("items").findValuesAsString("channel")).containsExactlyInAnyOrder("EMAIL", "SMS");
    }

    @Test
    void anUnknownAccountIs404() {
        String token = tokenFor(register(), "SUPPORT_ADMIN");

        assertCode(client.get(path(UUID.randomUUID()), token), 404, "USER_NOT_FOUND");
    }

    @Test
    void withoutATokenIs401() {
        assertCode(client.get(path(UUID.randomUUID()), null), 401, "UNAUTHENTICATED");
    }

    @Test
    void aMemberOrAStaffRoleWithoutThePermissionIs403() {
        Account member = register();
        String memberToken = text(client.login(member.email(), PASSWORD), "accessToken");
        String financeToken = tokenFor(register(), "FINANCE_ADMIN");

        assertCode(client.get(path(member.id()), memberToken), 403, "FORBIDDEN");
        assertCode(client.get(path(member.id()), financeToken), 403, "FORBIDDEN");
    }

    @Test
    void theStaffHierarchyApplies() {
        Account support = register();
        String supportToken = tokenFor(support, "SUPPORT_ADMIN");
        Account peer = register();
        tokenFor(peer, "VERIFICATION_OFFICER"); // level 20, like support
        Account platform = register();
        String platformToken = tokenFor(platform, "PLATFORM_ADMIN");

        assertCode(client.get(path(peer.id()), supportToken), 403, "TARGET_NOT_BELOW_YOUR_LEVEL");
        assertCode(client.get(path(platform.id()), supportToken), 403, "TARGET_NOT_BELOW_YOUR_LEVEL");
        assertCode(client.get(path(support.id()), supportToken), 403, "CANNOT_ACT_ON_OWN_ACCOUNT");
        assertThat(client.get(path(support.id()), platformToken).getStatusCode().value())
                .isEqualTo(200);
    }
}
