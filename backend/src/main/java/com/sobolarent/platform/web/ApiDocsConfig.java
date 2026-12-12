package com.sobolarent.platform.web;

import com.sobolarent.platform.security.PublicEndpoints;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.HeaderParameter;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import java.util.List;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.PathContainer;

/**
 * The OpenAPI description behind Swagger UI ({@code /swagger-ui.html}, off in the prod profile).
 * Endpoints describe themselves with {@code @Operation} and {@code @ApiResponse}; this class adds
 * what is the same everywhere, so controllers stay short:
 *
 * <ul>
 *   <li>bearer sign-in (the Authorize button), dropped from the endpoints in {@link PublicEndpoints};
 *   <li>the error body (RFC 9457 problem with {@code code} and {@code traceId}) on every 4xx/5xx;
 *   <li>401 on every protected endpoint, and the optional {@code X-Client-Platform} header.
 * </ul>
 */
@Configuration(proxyBeanMethods = false)
class ApiDocsConfig {

    static final String BEARER = "bearer";
    static final String PROBLEM = "Problem";

    @Bean
    OpenAPI sobolaRentOpenApi() {
        return new OpenAPI()
                .info(new Info().title("Sobola Rent API").version("v1").description("""
                                Rental management and marketplace for Uganda.

                                **Signing in.** Call `POST /api/v1/auth/login` (or register), copy `accessToken`, \
                                click **Authorize** and paste it. Access tokens last 15 minutes; renew them with \
                                `POST /api/v1/auth/refresh`.

                                **Errors** are RFC 9457 problems: `status`, `title`, `detail`, a stable `code` \
                                that apps branch on, and the `traceId` to quote to support. Validation errors \
                                list every bad field in `errors`.

                                **Headers.** `X-Client-Platform` (`WEB`, `ANDROID`, `IOS`) says which app is \
                                calling; on the web the refresh token travels in an HttpOnly cookie instead of the \
                                body. Every answer carries `X-Request-Id`. Money endpoints need an \
                                `Idempotency-Key` header.

                                Phones are Ugandan (`0772…` or `+256772…`), amounts are whole UGX, business \
                                dates are Africa/Kampala days."""))
                .components(new Components()
                        .addSecuritySchemes(
                                BEARER,
                                new SecurityScheme()
                                        .type(SecurityScheme.Type.HTTP)
                                        .scheme("bearer")
                                        .bearerFormat("JWT")
                                        .description("The accessToken from sign-in, register or refresh.")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER));
    }

    @Bean
    OpenApiCustomizer commonApiDocs(List<PublicEndpoints> publicEndpoints) {
        List<PublicEndpoints.Endpoint> open = publicEndpoints.stream()
                .flatMap(group -> group.endpoints().stream())
                .toList();
        return openApi -> {
            // Registered here, after generation: springdoc rebuilds the schemas it finds itself.
            openApi.getComponents().addSchemas(PROBLEM, problemSchema());
            if (openApi.getPaths() == null) {
                return;
            }
            openApi.getPaths()
                    .forEach((path, item) -> item.readOperationsMap().forEach((method, operation) -> {
                        boolean isPublic = open.stream()
                                .anyMatch(endpoint -> endpoint.matches(method.name(), PathContainer.parsePath(path)));
                        if (isPublic) {
                            operation.setSecurity(List.of()); // no padlock: no token needed
                        } else {
                            addResponseIfAbsent(
                                    operation, "401", "Not signed in, or the access token expired: `UNAUTHENTICATED`.");
                        }
                        addClientPlatformHeader(operation);
                        useProblemBodyForErrors(operation);
                    }));
        };
    }

    private static void addResponseIfAbsent(Operation operation, String status, String description) {
        if (operation.getResponses() != null && !operation.getResponses().containsKey(status)) {
            operation.getResponses().addApiResponse(status, new ApiResponse().description(description));
        }
    }

    private static void addClientPlatformHeader(Operation operation) {
        boolean present = operation.getParameters() != null
                && operation.getParameters().stream()
                        .anyMatch(p -> RequestIdFilter.CLIENT_PLATFORM_HEADER.equalsIgnoreCase(p.getName()));
        if (!present) {
            operation.addParametersItem(new HeaderParameter()
                    .name(RequestIdFilter.CLIENT_PLATFORM_HEADER)
                    .required(false)
                    .description("Which app is calling. On WEB the refresh token is an HttpOnly cookie.")
                    .schema(new StringSchema()._enum(List.of("WEB", "ANDROID", "IOS"))));
        }
    }

    private static void useProblemBodyForErrors(Operation operation) {
        if (operation.getResponses() == null) {
            return;
        }
        operation.getResponses().forEach((status, response) -> {
            if (status.startsWith("4") || status.startsWith("5")) { // springdoc would show the success body
                response.setContent(new Content()
                        .addMediaType(
                                "application/problem+json",
                                new MediaType().schema(new Schema<>().$ref("#/components/schemas/" + PROBLEM))));
            }
        });
    }

    @SuppressWarnings("rawtypes")
    private static Schema problemSchema() {
        return new ObjectSchema()
                .description("Every error answer (RFC 9457).")
                .addProperty("status", new IntegerSchema().example(409))
                .addProperty("title", new StringSchema().example("Conflict"))
                .addProperty("detail", new StringSchema().example("This email is already registered."))
                .addProperty(
                        "code",
                        new StringSchema()
                                .description("Stable error code; apps branch on it, never on the text.")
                                .example("EMAIL_ALREADY_REGISTERED"))
                .addProperty(
                        "traceId",
                        new StringSchema()
                                .description("Quote it to support: it finds the request in the logs.")
                                .example("7d515318-1a4b-4ed0-9964-edee9c9d1c38"))
                .addProperty(
                        "errors",
                        new ArraySchema()
                                .description("Validation errors only: every bad field.")
                                .items(new ObjectSchema()
                                        .addProperty("field", new StringSchema().example("password"))
                                        .addProperty(
                                                "message", new StringSchema().example("Use at least 12 characters."))))
                .required(List.of("status", "title", "code"));
    }
}
