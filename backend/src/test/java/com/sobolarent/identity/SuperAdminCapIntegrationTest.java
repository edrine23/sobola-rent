package com.sobolarent.identity;

import static com.sobolarent.identity.IdentityTestClient.text;
import static com.sobolarent.identity.StaffTestSupport.reason;
import static com.sobolarent.identity.StaffTestSupport.staffEmail;
import static org.assertj.core.api.Assertions.assertThat;

import com.sobolarent.identity.StaffTestSupport.Account;
import com.sobolarent.notifications.delivery.LogNotificationSender;
import com.sobolarent.testsupport.AbstractIntegrationTest;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;

/**
 * At most 2 live super admins, never none. Each test starts with no super admin in the database and
 * puts the existing ones back afterwards.
 */
class SuperAdminCapIntegrationTest extends AbstractIntegrationTest {

    @LocalServerPort
    int port;

    @Autowired
    LogNotificationSender sender;

    private IdentityTestClient client;
    private StaffTestSupport staff;
    private List<Map<String, Object>> existing;

    @BeforeEach
    void setUp() {
        client = new IdentityTestClient(port);
        staff = new StaffTestSupport(client, sender, ownerJdbc());
        existing =
                ownerJdbc().queryForList("SELECT user_id FROM sobola_rent.user_role WHERE role_code = 'SUPER_ADMIN'");
        ownerJdbc().update("DELETE FROM sobola_rent.user_role WHERE role_code = 'SUPER_ADMIN'");
    }

    @AfterEach
    void restore() {
        ownerJdbc().update("DELETE FROM sobola_rent.user_role WHERE role_code = 'SUPER_ADMIN'");
        for (Map<String, Object> row : existing) {
            ownerJdbc()
                    .update(
                            "INSERT INTO sobola_rent.user_role (user_id, role_code) VALUES (?, 'SUPER_ADMIN')",
                            row.get("user_id"));
        }
    }

    private static int status(ResponseEntity<?> response) {
        return response.getStatusCode().value();
    }

    @Test
    void aSuperAdminMayAppointOneMoreAndThenTheCapHolds() {
        Account first = staff.staff("SUPER_ADMIN");

        assertThat(status(staff.invite(first, staffEmail(), "SUPER_ADMIN"))).isEqualTo(201);
        ResponseEntity<JsonNode> third = staff.invite(first, staffEmail(), "SUPER_ADMIN");
        assertThat(status(third)).isEqualTo(409);
        assertThat(text(third, "code")).isEqualTo("SUPER_ADMIN_LIMIT_REACHED");
    }

    @Test
    void twoSimultaneousAppointmentsCannotBothTakeTheLastPlace() throws Exception {
        Account first = staff.staff("SUPER_ADMIN");
        Callable<Integer> appoint = () -> status(staff.invite(first, staffEmail(), "SUPER_ADMIN"));

        List<Integer> statuses;
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            List<Future<Integer>> results = pool.invokeAll(List.of(appoint, appoint));
            statuses = List.of(results.get(0).get(), results.get(1).get());
        }
        assertThat(statuses).containsExactlyInAnyOrder(201, 409);
    }

    @Test
    void superAdminsMayCloseEachOtherAndAClosedAccountFreesItsPlace() {
        Account first = staff.staff("SUPER_ADMIN");
        Account second = staff.staff("SUPER_ADMIN");
        assertThat(status(staff.invite(first, staffEmail(), "SUPER_ADMIN"))).isEqualTo(409);

        assertThat(status(client.post(
                        "/api/v1/admin/staff/" + second.id() + "/deactivate", first.accessToken(), reason("Left"))))
                .isEqualTo(204);
        assertThat(status(staff.invite(first, staffEmail(), "SUPER_ADMIN"))).isEqualTo(201);
    }

    @Test
    void aSuperAdminMayDemoteAnotherButNeverThemselves() {
        Account first = staff.staff("SUPER_ADMIN");
        Account second = staff.staff("SUPER_ADMIN");

        ResponseEntity<JsonNode> self = client.put(
                "/api/v1/admin/staff/" + first.id() + "/roles",
                first.accessToken(),
                "{\"roles\":[\"PLATFORM_ADMIN\"],\"reason\":\"x\"}");
        assertThat(status(self)).isEqualTo(403);
        assertThat(text(self, "code")).isEqualTo("CANNOT_ACT_ON_OWN_ACCOUNT");

        ResponseEntity<JsonNode> demoted = client.put(
                "/api/v1/admin/staff/" + second.id() + "/roles",
                first.accessToken(),
                "{\"roles\":[\"PLATFORM_ADMIN\"],\"reason\":\"Rotation\"}");
        assertThat(status(demoted)).isEqualTo(200);
        assertThat(demoted.getBody().path("roles").toString()).isEqualTo("[\"PLATFORM_ADMIN\"]");

        // A platform admin cannot touch a super admin.
        ResponseEntity<JsonNode> upward =
                client.post("/api/v1/admin/staff/" + first.id() + "/deactivate", second.accessToken(), reason("Coup"));
        assertThat(status(upward)).isEqualTo(403);
        assertThat(text(upward, "code")).isEqualTo("TARGET_NOT_BELOW_YOUR_LEVEL");
    }
}
