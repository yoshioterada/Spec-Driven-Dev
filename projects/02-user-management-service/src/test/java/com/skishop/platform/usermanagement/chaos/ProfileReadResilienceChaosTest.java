package com.skishop.platform.usermanagement.chaos;

import static org.assertj.core.api.Assertions.assertThat;

import com.skishop.platform.usermanagement.application.CreateProfileCommand;
import com.skishop.platform.usermanagement.application.ProfileApplicationService;
import com.skishop.platform.usermanagement.application.ProfileCreationResult;
import com.skishop.platform.usermanagement.application.ProfileView;
import com.skishop.platform.usermanagement.domain.repository.OutboxEventRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfileCreationRequestRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfileDeletionRequestRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfilePreferenceRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfileRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfileSessionProjectionRepository;
import com.skishop.platform.usermanagement.domain.repository.RoleAssignmentRepository;
import com.skishop.platform.usermanagement.domain.repository.RoleAuditRepository;
import com.skishop.platform.usermanagement.domain.repository.RoleApprovalRepository;
import eu.rekawek.toxiproxy.Proxy;
import eu.rekawek.toxiproxy.ToxiproxyClient;
import eu.rekawek.toxiproxy.model.ToxicDirection;
import eu.rekawek.toxiproxy.model.toxic.Timeout;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.io.IOException;
import java.util.Locale;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.ToxiproxyContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.lifecycle.Startables;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

@Testcontainers
@SpringBootTest
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Tag("chaos")
class ProfileReadResilienceChaosTest {

    private static final Network NETWORK = Network.newNetwork();

    @Container
    @SuppressWarnings("resource")
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("user_mgmt_chaos")
            .withUsername("test")
            .withPassword("test")
            .withNetwork(NETWORK)
        .withNetworkAliases("postgres-chaos")
        .waitingFor(Wait.forListeningPort());

    @Container
    @SuppressWarnings("resource")
    private static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine")
            .withExposedPorts(6379)
            .withNetwork(NETWORK)
        .withNetworkAliases("redis-chaos")
        .waitingFor(Wait.forListeningPort());

    @Container
    @SuppressWarnings("resource")
    private static final ToxiproxyContainer TOXIPROXY = new ToxiproxyContainer("ghcr.io/shopify/toxiproxy:2.9.0")
            .withNetwork(NETWORK);

    private static Proxy postgresProxy;
    private static final AtomicBoolean CONTAINERS_STARTED = new AtomicBoolean(false);

    @Autowired
    private ProfileApplicationService profileApplicationService;

    @Autowired
    private ProfileRepository profileRepository;

    @Autowired
    private ProfileCreationRequestRepository profileCreationRequestRepository;

    @Autowired
    private ProfileDeletionRequestRepository profileDeletionRequestRepository;

    @Autowired
    private ProfileSessionProjectionRepository profileSessionProjectionRepository;

    @Autowired
    private ProfilePreferenceRepository profilePreferenceRepository;

    @Autowired
    private RoleAssignmentRepository roleAssignmentRepository;

    @Autowired
    private RoleApprovalRepository roleApprovalRepository;

    @Autowired
    private RoleAuditRepository roleAuditRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private MeterRegistry meterRegistry;

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        if (CONTAINERS_STARTED.compareAndSet(false, true)) {
            Startables.deepStart(Stream.of(POSTGRES, REDIS, TOXIPROXY)).join();
        }
        if (postgresProxy == null) {
            try {
                ToxiproxyClient client = new ToxiproxyClient(TOXIPROXY.getHost(), TOXIPROXY.getControlPort());
                postgresProxy = client.createProxy("postgres-chaos-proxy", "0.0.0.0:8666", "postgres-chaos:5432");
            } catch (IOException ex) {
                throw new IllegalStateException("Failed to create ToxiProxy for Postgres", ex);
            }
        }
        String[] listenParts = postgresProxy.getListen().split(":");
        int proxyPort = Integer.parseInt(listenParts[listenParts.length - 1]);
        registry.add(
                "spring.datasource.url",
                () -> String.format(
                        "jdbc:postgresql://%s:%d/%s",
                        TOXIPROXY.getHost(),
                        TOXIPROXY.getMappedPort(proxyPort),
                        POSTGRES.getDatabaseName()));
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
        registry.add("spring.datasource.hikari.connection-timeout", () -> "2000");
        registry.add("spring.datasource.hikari.validation-timeout", () -> "1000");
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "6");
        registry.add("spring.datasource.hikari.minimum-idle", () -> "1");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.liquibase.change-log", () -> "classpath:db/changelog/db.changelog-master.yaml");
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("privacy.batch.enabled", () -> "false");
        registry.add("resilience4j.retry.instances.profile-read.max-attempts", () -> "1");
        registry.add("resilience4j.retry.instances.profile-read.wait-duration", () -> "PT0.05S");
    }

    @AfterEach
    void cleanState() {
        roleAuditRepository.deleteAll();
        roleApprovalRepository.deleteAll();
        roleAssignmentRepository.deleteAll();
        outboxEventRepository.deleteAll();
        profilePreferenceRepository.deleteAll();
        profileSessionProjectionRepository.deleteAll();
        profileDeletionRequestRepository.deleteAll();
        profileCreationRequestRepository.deleteAll();
        profileRepository.deleteAll();
        if (redisTemplate != null) {
            redisTemplate.execute((RedisCallback<Void>) connection -> {
                connection.serverCommands().flushDb();
                return null;
            });
        }
    }

    @Test
    void getProfileFallsBackToCacheWhenDatabaseConnectivityIsLost() {
        CreateProfileCommand command = new CreateProfileCommand(
                "Chaos",
                "Runner",
                "chaos.runner@example.com",
                Locale.JAPAN,
                true,
                "chaos-correlation",
                "chaos-trace");

        ProfileCreationResult creationResult = profileApplicationService.createProfile("chaos-idem-1", command);
        String profileId = creationResult.profile().getId();

        ProfileView cachedView = profileApplicationService.getProfile(profileId);
        assertThat(cachedView.email()).isEqualTo("chaos.runner@example.com");

        Counter fallbackCounter = meterRegistry.counter("user.profile.cache.events", "event", "fallback");
        double baseline = fallbackCounter.count();

        try {
            Timeout timeout = postgresProxy.toxics().timeout("db-timeout", ToxicDirection.DOWNSTREAM, 1);
            try {
                ProfileView fallbackView = profileApplicationService.getProfile(profileId);
                assertThat(fallbackView.email()).isEqualTo("chaos.runner@example.com");
                assertThat(meterRegistry.get("user.profile.cache.events")
                                .tag("event", "fallback")
                                .counter()
                                .count())
                        .isEqualTo(baseline + 1.0d);
            } finally {
                timeout.remove();
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to configure ToxiProxy timeout toxic", ex);
        }
    }
}
