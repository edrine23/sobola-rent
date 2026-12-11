package com.sobolarent;

import static org.assertj.core.api.Assertions.assertThat;

import com.sobolarent.testsupport.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.web.client.RestClient;

class ApplicationIntegrationTest extends AbstractIntegrationTest {

    @LocalServerPort
    int port;

    @Test
    void startsAndReportsHealthy() {
        String body = RestClient.create("http://localhost:" + port)
                .get()
                .uri("/actuator/health")
                .retrieve()
                .body(String.class);

        assertThat(body).contains("\"status\":\"UP\"");
    }
}
