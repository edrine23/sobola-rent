package com.sobolarent.identity;

import static com.sobolarent.identity.IdentityTestClient.PASSWORD;
import static com.sobolarent.identity.IdentityTestClient.text;

import com.sobolarent.identity.IdentityTestClient.Person;
import com.sobolarent.notifications.delivery.LogNotificationSender;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

/** Staff accounts for tests: signed-in actors with chosen roles, invitations and their links. */
final class StaffTestSupport {

    private static final Pattern TOKEN = Pattern.compile("#token=([A-Za-z0-9_-]{43})");

    /** A signed-in account. */
    record Account(UUID id, String email, String phone, String accessToken, String refreshToken) {}

    private final IdentityTestClient client;
    private final SentMessages sent;
    private final JdbcTemplate owner;

    /** @param owner a connection as the schema owner (the app role cannot grant roles) */
    StaffTestSupport(IdentityTestClient client, LogNotificationSender sender, JdbcTemplate owner) {
        this.client = client;
        this.sent = new SentMessages(sender);
        this.owner = owner;
    }

    /** A new member, signed in. */
    Account member() {
        Person person = Person.random();
        JsonNode session = client.registered(person);
        return new Account(
                UUID.fromString(session.path("user").path("id").asString()),
                person.email(),
                session.path("user").path("phone").asString(),
                session.path("accessToken").asString(),
                session.path("refreshToken").asString());
    }

    /**
     * An account holding {@code roles}, signed in after they were granted (so its first token carries
     * them). Built from a member, as the role is all the hierarchy looks at.
     */
    Account staff(String... roles) {
        Account member = member();
        for (String role : roles) {
            owner.update("INSERT INTO sobola_rent.user_role (user_id, role_code) VALUES (?, ?)", member.id(), role);
        }
        ResponseEntity<JsonNode> login = client.login(member.email(), PASSWORD);
        return new Account(
                member.id(), member.email(), member.phone(), text(login, "accessToken"), text(login, "refreshToken"));
    }

    static String staffEmail() {
        return "staff." + ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_999_999_999L) + "@sobolarent.com";
    }

    ResponseEntity<JsonNode> invite(Account actor, String email, String... roles) {
        String roleList = Arrays.stream(roles).map(role -> "\"" + role + "\"").collect(Collectors.joining(","));
        return client.post("/api/v1/admin/staff", actor.accessToken(), """
                {"firstName":"Grace","lastName":"Nansubuga","email":"%s","roles":[%s]}""".formatted(email, roleList));
    }

    /** The token in invitation email number {@code previousCount + 1} to {@code email}. */
    String invitationToken(String email, int previousCount) {
        Matcher matcher = TOKEN.matcher(sent.next(email, previousCount).body());
        if (!matcher.find()) {
            throw new AssertionError("The message to " + email + " has no invitation link");
        }
        return matcher.group(1);
    }

    ResponseEntity<JsonNode> accept(String token, String password) {
        return client.post(
                "/api/v1/auth/staff-invitation/accept",
                null,
                "{\"token\":\"%s\",\"password\":\"%s\"}".formatted(token, password));
    }

    /** Invites, accepts and signs in a real staff account (organisation address, staff roles only). */
    Account invitedAndAccepted(Account inviter, String... roles) {
        String email = staffEmail();
        ResponseEntity<JsonNode> invited = invite(inviter, email, roles);
        if (invited.getStatusCode().value() != 201) {
            throw new IllegalStateException("Invitation failed: " + invited.getBody());
        }
        accept(invitationToken(email, 0), PASSWORD);
        ResponseEntity<JsonNode> login = client.login(email, PASSWORD);
        return new Account(
                UUID.fromString(text(invited, "id")),
                email,
                null,
                text(login, "accessToken"),
                text(login, "refreshToken"));
    }

    static String reason(String reason) {
        return "{\"reason\":\"" + reason + "\"}";
    }
}
