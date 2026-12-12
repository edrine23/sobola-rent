package com.sobolarent.platform;

import static org.assertj.core.api.Assertions.assertThat;

import com.sobolarent.testsupport.AbstractIntegrationTest;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

/** The OpenAPI description behind Swagger UI: complete, with sign-in and error shapes. */
class ApiDocsIntegrationTest extends AbstractIntegrationTest {

    @LocalServerPort
    int port;

    private JsonNode docs() {
        return RestClient.create("http://localhost:" + port)
                .get()
                .uri("/v3/api-docs")
                .retrieve()
                .body(JsonNode.class);
    }

    @Test
    void everyOperationHasASummaryATagAndItsAnswers() {
        List<String> undocumented = new ArrayList<>();
        docs().path("paths")
                .properties()
                .forEach(path -> path.getValue().properties().forEach(op -> {
                    JsonNode operation = op.getValue();
                    if (operation.path("summary").asString("").isBlank()
                            || operation.path("tags").isEmpty()
                            || operation.path("responses").isEmpty()) {
                        undocumented.add(op.getKey().toUpperCase() + " " + path.getKey());
                    }
                }));
        assertThat(undocumented).isEmpty();
    }

    @Test
    void publicEndpointsNeedNoTokenAndTheRestDo() {
        JsonNode docs = docs();
        assertThat(docs.at("/components/securitySchemes/bearer/scheme").asString())
                .isEqualTo("bearer");
        assertThat(docs.at("/paths/~1api~1v1~1auth~1login/post/security").isEmpty())
                .isTrue();
        JsonNode me = docs.at("/paths/~1api~1v1~1me/get");
        assertThat(me.has("security")).isFalse(); // inherits the global bearer requirement
        assertThat(me.at("/responses/401/description").asString()).contains("UNAUTHENTICATED");
    }

    @Test
    void errorsUseTheProblemShape() {
        JsonNode docs = docs();
        assertThat(docs.at(
                                "/paths/~1api~1v1~1auth~1register/post/responses/409/content/application~1problem+json/schema/$ref")
                        .asString())
                .isEqualTo("#/components/schemas/Problem");
        assertThat(docs.at("/components/schemas/Problem/properties/code").isMissingNode())
                .isFalse();
        assertThat(docs.at("/components/schemas/Problem/properties/traceId").isMissingNode())
                .isFalse();
    }
}
