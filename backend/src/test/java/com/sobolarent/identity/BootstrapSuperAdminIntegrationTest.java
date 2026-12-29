package com.sobolarent.identity;

import static com.sobolarent.identity.IdentityTestClient.text;
import static org.assertj.core.api.Assertions.assertThat;

import com.sobolarent.testsupport.AbstractIntegrationTest;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * The first super admin: created once from settings, staff session lifetimes, forced password change.
 * Configured with the variable names, as plain properties: exactly how the dev profile reads them
 * from ./.env, where Spring's relaxed binding does not apply.
 */
@TestPropertySource(
        properties = {
            "APP_IDENTITY_BOOTSTRAP_ADMIN_EMAIL=Founder@Example.com",
            "APP_IDENTITY_BOOTSTRAP_ADMIN_PASSWORD=" + BootstrapSuperAdminIntegrationTest.PASSWORD,
            "APP_IDENTITY_BOOTSTRAP_ADMIN_FIRST_NAME=Grace",
            "APP_IDENTITY_BOOTSTRAP_ADMIN_LAST_NAME=Nansubuga",
            "APP_IDENTITY_BOOTSTRAP_ADMIN_PHONE=0789999901"
        })
class BootstrapSuperAdminIntegrationTest extends AbstractIntegrationTest {

    static final String PASSWORD = "first-admin-temporary-pass";

    @LocalServerPort
    int port;

    @Autowired
    ApplicationRunner bootstrapSuperAdmin;

    @Test
    void theConfiguredAdminCanSignInAndMustChangeThePasswordFirst() {
        IdentityTestClient client = new IdentityTestClient(port);

        ResponseEntity<JsonNode> login = client.login("founder@example.com", PASSWORD);

        assertThat(login.getStatusCode().value()).isEqualTo(200);
        assertThat(login.getBody().path("user").path("roles").toString()).isEqualTo("[\"SUPER_ADMIN\"]");
        // Staff sessions are short: 12 hours unused.
        Instant expires = Instant.parse(text(login, "refreshTokenExpiresAt"));
        assertThat(Duration.between(Instant.now(), expires))
                .isBetween(Duration.ofHours(12).minusMinutes(1), Duration.ofHours(12));
        String token = text(login, "accessToken");
        JsonNode me = client.me(token).getBody();
        assertThat(me.path("mustChangePassword").asBoolean()).isTrue();
        assertThat(me.path("permissions").toString()).contains("settings:manage");

        ResponseEntity<JsonNode> changed = client.changePassword(token, PASSWORD, "a-much-better-admin-pass");

        assertThat(changed.getStatusCode().value()).isEqualTo(200);
        assertThat(client.me(text(changed, "accessToken"))
                        .getBody()
                        .path("mustChangePassword")
                        .asBoolean())
                .isFalse();
    }

    @Test
    void runningAgainNeverCreatesASecondAdmin() throws Exception {
        ApplicationArguments none = new DefaultApplicationArguments();

        bootstrapSuperAdmin.run(none);

        assertThat(ownerJdbc()
                        .queryForObject(
                                "SELECT count(*) FROM sobola_rent.user_role WHERE role_code = 'SUPER_ADMIN'",
                                Integer.class))
                .isEqualTo(1);
    }
}
