package com.route.notification.testcontainers;

import com.route.notification.NotificationApplication;
import com.route.notification.notification.entity.Notification;
import com.route.notification.notification.repository.NotificationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.Container;
import org.testcontainers.oracle.OracleContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies {@code database/migrations/V2__constraints_and_boolean_migration.sql}
 * on a throwaway Oracle 23ai Free container initialized with the OLD {@code main}
 * ({@code 170b13b}) schema containing sample notification rows, then boots
 * {@code notification-service} with {@code spring.jpa.hibernate.ddl-auto=validate}
 * to confirm {@code is_read} boolean preservation and schema validation.
 */
class OracleNotifyV2MigrationIT {

    @Test
    void v2MigrationPreservesNotificationReadFlagsAndPassesNotifyDdlAutoValidate() throws Exception {
        try (OracleContainer oracle = new OracleContainer(DockerImageName.parse("gvenzl/oracle-free:23-slim-faststart"))
                .withCopyFileToContainer(
                        MountableFile.forHostPath(resolveRepoFile("database/init/01-create-users.sql")),
                        "/container-entrypoint-initdb.d/01-create-users.sql"
                )
                .withCopyFileToContainer(
                        MountableFile.forClasspathResource("sql/v1-old-lms-schema.sql"),
                        "/container-entrypoint-initdb.d/02-lms-schema.sql"
                )
                .withCopyFileToContainer(
                        MountableFile.forClasspathResource("sql/v1-old-notification-schema.sql"),
                        "/container-entrypoint-initdb.d/03-notification-schema.sql"
                )
                .withCopyFileToContainer(
                        MountableFile.forHostPath(resolveRepoFile("database/migrations/V2__constraints_and_boolean_migration.sql")),
                        "/tmp/V2__constraints_and_boolean_migration.sql"
                )
                .withStartupTimeout(Duration.ofMinutes(3))) {

            oracle.start();

            // 1. Seed sample rows into OLD v1 NOTIFY schema (is_read NUMBER(1): 1 and 0)
            try (Connection conn = DriverManager.getConnection(oracle.getJdbcUrl(), "notify", "ChangeMeNotifyPassword123");
                 Statement st = conn.createStatement()) {
                st.execute("INSERT INTO notifications (id, user_id, type, title, message, is_read) VALUES (1, 1001, 'ENROLLMENT_CONFIRMED', 'Read One', 'Already read', 1)");
                st.execute("INSERT INTO notifications (id, user_id, type, title, message, is_read) VALUES (2, 1001, 'SUBMISSION_GRADED', 'Unread One', 'Not read yet', 0)");
            }

            // 2. Execute the actual V2 migration script via sqlplus as SYSDBA
            Container.ExecResult execResult = oracle.execInContainer(
                    "sh", "-c",
                    "sqlplus -s \"sys/${ORACLE_PASSWORD}@//localhost:1521/FREEPDB1\" as sysdba <<'EOF'\n"
                            + "WHENEVER SQLERROR EXIT SQL.SQLCODE;\n"
                            + "@/tmp/V2__constraints_and_boolean_migration.sql\n"
                            + "EXIT;\n"
                            + "EOF"
            );
            assertThat(execResult.getExitCode())
                    .as("V2 migration sqlplus output:\nSTDOUT:\n%s\nSTDERR:\n%s", execResult.getStdout(), execResult.getStderr())
                    .isZero();

            // 3. Boot real notification-service context with ddl-auto=validate against migrated Oracle DB
            try (ConfigurableApplicationContext ctx = new SpringApplicationBuilder(NotificationApplication.class)
                    .web(WebApplicationType.SERVLET)
                    .profiles("testcontainers")
                    .run(
                            "--server.port=0",
                            "--spring.datasource.url=" + oracle.getJdbcUrl(),
                            "--spring.datasource.username=notify",
                            "--spring.datasource.password=ChangeMeNotifyPassword123",
                            "--spring.datasource.driver-class-name=oracle.jdbc.OracleDriver",
                            "--spring.jpa.hibernate.ddl-auto=validate"
                    )) {

                NotificationRepository repo = ctx.getBean(NotificationRepository.class);
                JdbcTemplate jdbc = ctx.getBean(JdbcTemplate.class);

                Notification readNotif = repo.findById(1L).orElseThrow();
                Notification unreadNotif = repo.findById(2L).orElseThrow();
                assertThat(readNotif.getRead()).isTrue();
                assertThat(unreadNotif.getRead()).isFalse();

                String dataType = jdbc.queryForObject(
                        "SELECT data_type FROM user_tab_columns WHERE table_name = 'NOTIFICATIONS' AND column_name = 'IS_READ'",
                        String.class
                );
                assertThat(dataType).isEqualToIgnoringCase("BOOLEAN");

                // Verify IDX_NOTIFICATIONS_USER_READ was recreated cleanly with (user_id ASC, is_read ASC, created_at DESC)
                String indexStatus = jdbc.queryForObject(
                        "SELECT status FROM user_indexes WHERE index_name = 'IDX_NOTIFICATIONS_USER_READ' AND table_name = 'NOTIFICATIONS'",
                        String.class
                );
                assertThat(indexStatus).isEqualToIgnoringCase("VALID");

                var indexedCols = jdbc.queryForList(
                        "SELECT column_position, column_name, descend FROM user_ind_columns "
                                + "WHERE index_name = 'IDX_NOTIFICATIONS_USER_READ' ORDER BY column_position"
                );
                assertThat(indexedCols).hasSize(3);
                assertThat(indexedCols.get(0).get("COLUMN_NAME")).isEqualTo("USER_ID");
                assertThat(indexedCols.get(0).get("DESCEND")).isEqualTo("ASC");
                assertThat(indexedCols.get(1).get("COLUMN_NAME")).isEqualTo("IS_READ");
                assertThat(indexedCols.get(1).get("DESCEND")).isEqualTo("ASC");
                assertThat(indexedCols.get(2).get("DESCEND")).isEqualTo("DESC");

                String descExpr = jdbc.queryForObject(
                        "SELECT column_expression FROM user_ind_expressions "
                                + "WHERE index_name = 'IDX_NOTIFICATIONS_USER_READ' AND column_position = 3",
                        String.class
                );
                assertThat(descExpr).containsIgnoringCase("CREATED_AT");
            }
        }
    }

    private static Path resolveRepoFile(String relativePath) {
        Path fromModule = Paths.get("..", relativePath).toAbsolutePath().normalize();
        if (Files.isRegularFile(fromModule)) {
            return fromModule;
        }
        Path fromRoot = Paths.get(relativePath).toAbsolutePath().normalize();
        if (Files.isRegularFile(fromRoot)) {
            return fromRoot;
        }
        throw new IllegalStateException("Could not locate repo file: " + relativePath);
    }
}
