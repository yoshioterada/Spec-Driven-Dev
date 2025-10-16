package com.skishop.platform.usermanagement.support;

import com.skishop.platform.usermanagement.domain.repository.OutboxEventRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfileAuditRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfileContactRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfileConsentRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfileCreationRequestRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfileDeletionRequestRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfileAnonymizationBackupRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfilePreferenceRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfileRepository;
import com.skishop.platform.usermanagement.domain.repository.RoleApprovalRepository;
import com.skishop.platform.usermanagement.domain.repository.RoleAssignmentRepository;
import com.skishop.platform.usermanagement.domain.repository.RoleAuditRepository;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
public abstract class AbstractIntegrationTest {

    @Container
    @SuppressWarnings("resource")
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("user_management_test")
            .withUsername("test")
            .withPassword("test");

    private static final String DEFAULT_REDIS_HOST = Optional.ofNullable(System.getenv("USER_MANAGEMENT_REDIS_HOST"))
            .filter(value -> !value.isBlank())
            .orElse("localhost");

    private static final int DEFAULT_REDIS_PORT = parsePort(System.getenv("USER_MANAGEMENT_REDIS_PORT"), 6380);

    private static final String REDIS_HOST;

    private static final int REDIS_PORT;

    static {
        POSTGRES.start();
        String candidateHost = DEFAULT_REDIS_HOST;
        int candidatePort = DEFAULT_REDIS_PORT;

        if (isRedisReachable(candidateHost, candidatePort, Duration.ofSeconds(1))) {
            REDIS_HOST = candidateHost;
            REDIS_PORT = candidatePort;
        } else {
            @SuppressWarnings("resource")
            GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);
            redis.start();
            REDIS_HOST = redis.getHost();
            REDIS_PORT = redis.getMappedPort(6379);
            Runtime.getRuntime().addShutdownHook(new Thread(redis::stop));
        }
    }

    @Autowired
    private ProfileCreationRequestRepository profileCreationRequestRepository;

    @Autowired
    private ProfileAuditRepository profileAuditRepository;

    @Autowired
    private ProfileContactRepository profileContactRepository;

    @Autowired
    private ProfileConsentRepository profileConsentRepository;

    @Autowired
    private ProfilePreferenceRepository profilePreferenceRepository;

    @Autowired
    private ProfileDeletionRequestRepository profileDeletionRequestRepository;

    @Autowired
    private ProfileAnonymizationBackupRepository profileAnonymizationBackupRepository;

    @Autowired
    private ProfileRepository profileRepository;

    @Autowired
    private RoleAuditRepository roleAuditRepository;

    @Autowired
    private RoleApprovalRepository roleApprovalRepository;

    @Autowired
    private RoleAssignmentRepository roleAssignmentRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @AfterEach
    protected void cleanDatabase() {
        roleAuditRepository.deleteAll();
        roleApprovalRepository.deleteAll();
        roleAssignmentRepository.deleteAll();
        outboxEventRepository.deleteAll();
        profileAnonymizationBackupRepository.deleteAll();
        profileCreationRequestRepository.deleteAll();
        profileDeletionRequestRepository.deleteAll();
        profileConsentRepository.deleteAll();
        profilePreferenceRepository.deleteAll();
        profileContactRepository.deleteAll();
        profileAuditRepository.deleteAll();
        profileRepository.deleteAll();
        if (redisTemplate != null) {
            redisTemplate.execute((RedisCallback<Void>) connection -> {
                connection.serverCommands().flushDb();
                return null;
            });
        }
    }

    @DynamicPropertySource
    static void registerDataSourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.liquibase.change-log", () -> "classpath:db/changelog/db.changelog-master.yaml");
        registry.add("spring.data.redis.host", () -> REDIS_HOST);
        registry.add("spring.data.redis.port", () -> REDIS_PORT);
    }

    private static boolean isRedisReachable(String host, int port, Duration timeout) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), (int) timeout.toMillis());
            return true;
        } catch (IOException ex) {
            return false;
        }
    }

    private static int parsePort(String candidate, int fallback) {
        if (candidate == null || candidate.isBlank()) {
            return fallback;
        }
        try {
            return Integer.parseInt(candidate);
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }
}
