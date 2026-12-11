package com.sobolarent.testsupport;

import org.junit.jupiter.api.Tag;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

/**
 * Base for every test that needs the full application and a real database (requires Docker).
 *
 * <p>One Postgres container is shared by the whole test JVM. It is set up exactly like
 * production (same major version, same {@code deploy/postgres/init/01-roles.sh}): Flyway migrates
 * as the owner role and the application connects as the restricted app role.
 *
 * <p>Skip these in a quick run: {@code ./mvnw test -DexcludedGroups=integration}
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Tag("integration")
public abstract class AbstractIntegrationTest {

    public static final String POSTGRES_IMAGE = "postgres:18-alpine";
    protected static final String MIGRATOR = "sobola_migrator";
    protected static final String APP = "sobola_app";
    protected static final String MIGRATOR_PASSWORD = "migrator-test-password";
    private static final String APP_PASSWORD = "app-test-password";

    protected static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(POSTGRES_IMAGE)
            .withEnv("DB_MIGRATOR_PASSWORD", MIGRATOR_PASSWORD)
            .withEnv("DB_APP_PASSWORD", APP_PASSWORD)
            .withCopyFileToContainer(
                    MountableFile.forHostPath("deploy/postgres/init/01-roles.sh", 0755),
                    "/docker-entrypoint-initdb.d/01-roles.sh");

    static {
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", () -> APP);
        registry.add("spring.datasource.password", () -> APP_PASSWORD);
        registry.add("spring.flyway.user", () -> MIGRATOR);
        registry.add("spring.flyway.password", () -> MIGRATOR_PASSWORD);
    }

    /** A connection as the schema owner, for test set-up the app role is not allowed to do. */
    protected static JdbcTemplate ownerJdbc() {
        return new JdbcTemplate(new DriverManagerDataSource(POSTGRES.getJdbcUrl(), MIGRATOR, MIGRATOR_PASSWORD));
    }
}
