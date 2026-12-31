package com.route.notification.testcontainers;

import com.route.notification.notification.dto.InternalNotificationEvent;
import com.route.notification.notification.dto.NotificationResponse;
import com.route.notification.notification.entity.Notification;
import com.route.notification.notification.entity.NotificationType;
import com.route.notification.notification.repository.NotificationRepository;
import com.route.notification.notification.service.NotificationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.oracle.OracleContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Real Oracle 23ai Free Testcontainers integration tests for notification-service.
 * Initializes ONLY the NOTIFY schema ({@code 01-create-users.sql} + {@code 03-notification-schema.sql})
 * with zero LMS tables, proving strict database-per-service isolation and {@code ddl-auto=validate}.
 */
@SpringBootTest
@ActiveProfiles("testcontainers")
class OracleNotificationIT {

    public static final String ORACLE_IMAGE = "gvenzl/oracle-free:23-slim-faststart";

    private static final OracleContainer ORACLE = new OracleContainer(DockerImageName.parse(ORACLE_IMAGE))
            .withCopyFileToContainer(
                    MountableFile.forHostPath(resolveInitScript("01-create-users.sql")),
                    "/container-entrypoint-initdb.d/01-create-users.sql"
            )
            .withCopyFileToContainer(
                    MountableFile.forHostPath(resolveInitScript("03-notification-schema.sql")),
                    "/container-entrypoint-initdb.d/03-notification-schema.sql"
            )
            .withStartupTimeout(Duration.ofMinutes(3));

    static {
        ORACLE.start();
    }

    @Autowired private DataSource dataSource;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private NotificationRepository notificationRepository;
    @Autowired private NotificationService notificationService;
    @Autowired private TransactionTemplate transactionTemplate;

    @DynamicPropertySource
    static void registerContainerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", ORACLE::getJdbcUrl);
        registry.add("spring.datasource.username", () -> "notify");
        registry.add("spring.datasource.password", () -> "ChangeMeNotifyPassword123");
        registry.add("spring.datasource.driver-class-name", () -> "oracle.jdbc.OracleDriver");
    }

    @BeforeEach
    void setUp() {
        notificationRepository.deleteAll();
    }

    @AfterEach
    void tearDown() {
        notificationRepository.deleteAll();
    }

    @Test
    void schemaValidationAndStrictSchemaIsolationConfirmed() throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            DatabaseMetaData metaData = connection.getMetaData();
            assertThat(metaData.getDatabaseProductName()).containsIgnoringCase("Oracle");
            assertThat(metaData.getDriverName()).containsIgnoringCase("Oracle");
        }

        String currentUser = jdbcTemplate.queryForObject("SELECT USER FROM DUAL", String.class);
        assertThat(currentUser).isEqualToIgnoringCase("NOTIFY");

        java.util.List<String> notifyTables = jdbcTemplate.queryForList(
                "SELECT TABLE_NAME FROM USER_TABLES ORDER BY TABLE_NAME",
                String.class
        );
        assertThat(notifyTables).containsExactly("NOTIFICATIONS");

        java.util.List<String> notifyViews = jdbcTemplate.queryForList(
                "SELECT VIEW_NAME FROM USER_VIEWS ORDER BY VIEW_NAME",
                String.class
        );
        assertThat(notifyViews).isEmpty();

        // Strict isolation: no LMS tables exist in NOTIFY schema and no FKs exist on NOTIFICATIONS
        Integer foreignKeyCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM USER_CONSTRAINTS WHERE TABLE_NAME = 'NOTIFICATIONS' AND CONSTRAINT_TYPE = 'R'",
                Integer.class
        );
        assertThat(foreignKeyCount).isZero();
    }

    @Test
    void persistenceRetrievalReadUnreadStateAndNumericBooleanMappingWorkOnOracle() {
        long userId = 1001L;
        long otherUserId = 2002L;

        NotificationResponse enrolled = notificationService.createFromEvent(
                new InternalNotificationEvent.EnrollmentConfirmedPayload(userId, "Java Backend", "Spring 2027")
        );
        NotificationResponse graded = notificationService.createFromEvent(
                new InternalNotificationEvent.SubmissionGradedPayload(userId, "HW 1", new BigDecimal("91.50"))
        );
        NotificationResponse cert = notificationService.createFromEvent(
                new InternalNotificationEvent.CertificateIssuedPayload(userId, "Java Backend", "CERT2027")
        );
        notificationService.createFromEvent(
                new InternalNotificationEvent.EnrollmentConfirmedPayload(otherUserId, "Other Course", "Other Cohort")
        );

        assertThat(enrolled.id()).isPositive();
        assertThat(graded.id()).isGreaterThan(enrolled.id());
        assertThat(cert.id()).isGreaterThan(graded.id());
        assertThat(enrolled.read()).isFalse();

        // Verify raw Oracle NUMBER(1) is_read column stores 0 before markAsRead
        Integer rawBefore = jdbcTemplate.queryForObject(
                "SELECT is_read FROM notifications WHERE id = ?",
                Integer.class,
                enrolled.id()
        );
        assertThat(rawBefore).isEqualTo(0);

        assertThat(notificationService.getUnreadCount(userId).unreadCount()).isEqualTo(3L);
        assertThat(notificationService.getUnreadCount(otherUserId).unreadCount()).isEqualTo(1L);

        NotificationResponse marked = notificationService.markAsRead(enrolled.id(), userId);
        assertThat(marked.read()).isTrue();

        // Verify raw Oracle NUMBER(1) is_read column stores 1 after markAsRead
        Integer rawAfter = jdbcTemplate.queryForObject(
                "SELECT is_read FROM notifications WHERE id = ?",
                Integer.class,
                enrolled.id()
        );
        assertThat(rawAfter).isEqualTo(1);

        Page<NotificationResponse> allForUser = notificationService.getUserNotifications(userId, false, 0, 10);
        assertThat(allForUser.getTotalElements()).isEqualTo(3L);

        Page<NotificationResponse> unreadForUser = notificationService.getUserNotifications(userId, true, 0, 10);
        assertThat(unreadForUser.getTotalElements()).isEqualTo(2L);
        assertThat(notificationService.getUnreadCount(userId).unreadCount()).isEqualTo(2L);

        // User isolation on repository lookup
        assertThat(notificationRepository.findByIdAndUserId(enrolled.id(), otherUserId)).isEmpty();
        assertThat(notificationRepository.findByIdAndUserId(enrolled.id(), userId)).isPresent();
    }

    @Test
    void oracleNotNullAndCheckConstraintsAreEnforced() {
        // NOT NULL violation on title
        Notification missingTitle = new Notification();
        missingTitle.setUserId(3003L);
        missingTitle.setType(NotificationType.ENROLLMENT_CONFIRMED);
        missingTitle.setMessage("Message without title");
        assertThatThrownBy(() -> notificationRepository.saveAndFlush(missingTitle))
                .isInstanceOf(DataIntegrityViolationException.class);

        // CHECK constraint chk_notifications_type
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO notifications (user_id, type, title, message, is_read) VALUES (3003, 'INVALID_TYPE', 'T', 'M', 0)"
        )).isInstanceOf(DataIntegrityViolationException.class);

        // CHECK constraint chk_notifications_is_read (0 or 1)
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO notifications (user_id, type, title, message, is_read) VALUES (3003, 'ENROLLMENT_CONFIRMED', 'T', 'M', 2)"
        )).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void transactionRollbackRevertsNotificationPersistence() {
        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
            notificationService.createFromEvent(
                    new InternalNotificationEvent.EnrollmentConfirmedPayload(4004L, "Rollback Course", "Cohort R")
            );
            throw new IllegalStateException("Forced rollback on Oracle NOTIFY schema");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(notificationRepository.countByUserIdAndReadFalse(4004L)).isZero();
    }

    private static Path resolveInitScript(String filename) {
        Path fromModuleDir = Paths.get("..", "database", "init", filename).toAbsolutePath().normalize();
        if (Files.isRegularFile(fromModuleDir)) {
            return fromModuleDir;
        }
        Path fromRepoRoot = Paths.get("database", "init", filename).toAbsolutePath().normalize();
        if (Files.isRegularFile(fromRepoRoot)) {
            return fromRepoRoot;
        }
        throw new IllegalStateException("Could not locate Oracle init script: " + filename);
    }
}
