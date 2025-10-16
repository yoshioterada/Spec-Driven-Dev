package com.skishop.platform.authentication.testing;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Optional;
import org.opentest4j.TestAbortedException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.util.StringUtils;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

public abstract class PostgresTestContainer {

    private static final String EXTERNAL_JDBC_URL = System.getenv("AUTH_TEST_POSTGRES_JDBC_URL");
    private static final String EXTERNAL_USERNAME = System.getenv("AUTH_TEST_POSTGRES_USERNAME");
    private static final String EXTERNAL_PASSWORD = System.getenv("AUTH_TEST_POSTGRES_PASSWORD");
    private static final boolean USE_EXTERNAL = StringUtils.hasText(EXTERNAL_JDBC_URL);
    private static final boolean PREFER_TESTCONTAINERS = !"false".equalsIgnoreCase(
            System.getenv("AUTH_TEST_USE_TESTCONTAINERS"));

    private static final TestcontainersProvider TESTCONTAINERS = new TestcontainersProvider(USE_EXTERNAL);
    private static final EmbeddedPostgresProvider EMBEDDED = new EmbeddedPostgresProvider(USE_EXTERNAL);

    protected PostgresTestContainer() {
    }

    @DynamicPropertySource
    static void overrideDataSourceProperties(DynamicPropertyRegistry registry) {
        if (USE_EXTERNAL) {
            var username = Optional.ofNullable(EXTERNAL_USERNAME).filter(StringUtils::hasText).orElse("auth_user");
            var password = Optional.ofNullable(EXTERNAL_PASSWORD).filter(StringUtils::hasText).orElse("auth_password");
            registry.add("spring.datasource.url", () -> EXTERNAL_JDBC_URL);
            registry.add("spring.datasource.username", () -> username);
            registry.add("spring.datasource.password", () -> password);
            registry.add("spring.datasource.hikari.maximum-pool-size", () -> 5);
            registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
            return;
        }

        DatabaseDetails databaseDetails = Optional.of(PREFER_TESTCONTAINERS)
                .filter(Boolean::booleanValue)
                .flatMap(ignored -> TESTCONTAINERS.startIfAvailable())
                .orElseGet(EMBEDDED::start);

        registry.add("spring.datasource.url", databaseDetails::jdbcUrl);
        registry.add("spring.datasource.username", databaseDetails::username);
        registry.add("spring.datasource.password", databaseDetails::password);
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> 5);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
    }

    private record DatabaseDetails(String jdbcUrl, String username, String password) {
    }

    private static final class TestcontainersProvider {

        private final boolean disabled;
        private PostgreSQLContainer<?> container;
        private boolean started;

        private TestcontainersProvider(boolean disabled) {
            this.disabled = disabled;
        }

        synchronized Optional<DatabaseDetails> startIfAvailable() {
            if (disabled) {
                return Optional.empty();
            }
            if (started) {
                return Optional.of(toDetails());
            }
            try {
                container = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16.3-alpine"))
                        .withDatabaseName("auth_service")
                        .withUsername("auth_user")
                        .withPassword("auth_password");

                container.start();
                started = true;
                Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                    if (container != null && container.isRunning()) {
                        container.stop();
                    }
                }));
                return Optional.of(toDetails());
            } catch (RuntimeException ex) {
                if (container != null) {
                    try {
                        container.stop();
                    } catch (RuntimeException ignored) {
                        // noop - fall through to embedded fallback
                    } finally {
                        container = null;
                        started = false;
                    }
                }
                return Optional.empty();
            }
        }

        private DatabaseDetails toDetails() {
            return new DatabaseDetails(container.getJdbcUrl(), container.getUsername(), container.getPassword());
        }
    }

    private static final class EmbeddedPostgresProvider {

        private final boolean disabled;
        private EmbeddedPostgres embeddedPostgres;
        private boolean started;

        private EmbeddedPostgresProvider(boolean disabled) {
            this.disabled = disabled;
        }

        synchronized DatabaseDetails start() {
            if (disabled) {
                throw new TestAbortedException(
                        "Embedded Postgres is disabled; set AUTH_TEST_POSTGRES_JDBC_URL for an external database");
            }
            if (!started) {
                try {
                    embeddedPostgres = EmbeddedPostgres.builder().setPort(0).start();
                    initializeDatabase(embeddedPostgres);
                    started = true;
                    Runtime.getRuntime().addShutdownHook(new Thread(() -> closeQuietly(embeddedPostgres)));
                } catch (Exception ex) {
                    throw new TestAbortedException(
                            "Failed to start embedded Postgres; set AUTH_TEST_POSTGRES_JDBC_URL to use a managed instance",
                            ex);
                }
            }
            String jdbcUrl = embeddedPostgres.getJdbcUrl("auth_user", "auth_service");
            return new DatabaseDetails(jdbcUrl, "auth_user", "auth_password");
        }

        private void initializeDatabase(EmbeddedPostgres postgres) throws SQLException {
            try (Connection connection = postgres.getPostgresDatabase().getConnection();
                    Statement statement = connection.createStatement()) {
                statement.execute("""
                        DO $$
                        BEGIN
                            IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'auth_user') THEN
                                CREATE ROLE auth_user LOGIN PASSWORD 'auth_password';
                            END IF;
                        END
                        $$;
                        """);
                statement.execute("""
                        DO $$
                        BEGIN
                            IF NOT EXISTS (SELECT FROM pg_database WHERE datname = 'auth_service') THEN
                                CREATE DATABASE auth_service OWNER auth_user;
                            END IF;
                        END
                        $$;
                        """);
            }
        }

        private void closeQuietly(EmbeddedPostgres postgres) {
            try {
                if (postgres != null) {
                    postgres.close();
                }
            } catch (IOException ignored) {
                // Suppress close failures during JVM shutdown
            }
        }
    }
}
