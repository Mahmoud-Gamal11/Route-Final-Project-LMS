package com.route.lms.testcontainers;

import com.route.lms.RouteLmsApplication;
import com.route.lms.submission.entity.Submission;
import com.route.lms.submission.repository.SubmissionRepository;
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
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies {@code database/migrations/V2__constraints_and_boolean_migration.sql}
 * on a throwaway Oracle 23ai Free container initialized with the OLD {@code main}
 * ({@code 170b13b}) schema containing sample rows, then boots {@code lms-service}
 * with {@code spring.jpa.hibernate.ddl-auto=validate} to confirm schema compliance
 * and boolean preservation.
 */
class OracleV2MigrationIT {

    @Test
    void v2MigrationPreservesBooleanValuesAndPassesLmsDdlAutoValidate() throws Exception {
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
                        MountableFile.forHostPath(resolveRepoFile("database/init/04-report-view.sql")),
                        "/container-entrypoint-initdb.d/04-report-view.sql"
                )
                .withCopyFileToContainer(
                        MountableFile.forHostPath(resolveRepoFile("database/migrations/V2__constraints_and_boolean_migration.sql")),
                        "/tmp/V2__constraints_and_boolean_migration.sql"
                )
                .withCopyFileToContainer(
                        MountableFile.forHostPath(resolveRepoFile("database/migrations/V3__cohort_optimistic_locking_version.sql")),
                        "/tmp/V3__cohort_optimistic_locking_version.sql"
                )
                .withStartupTimeout(Duration.ofMinutes(3))) {

            oracle.start();

            // 1. Seed sample rows into OLD v1 schema (is_late NUMBER(1): 1 and 0)
            try (Connection conn = DriverManager.getConnection(oracle.getJdbcUrl(), "lms", "ChangeMeLmsPassword123");
                 Statement st = conn.createStatement()) {
                st.execute("INSERT INTO users (id, full_name, email, password, role) VALUES (1, 'Inst', 'inst@route.com', 'hash', 'INSTRUCTOR')");
                st.execute("INSERT INTO users (id, full_name, email, password, role) VALUES (2, 'Late Student', 'late@route.com', 'hash', 'STUDENT')");
                st.execute("INSERT INTO users (id, full_name, email, password, role) VALUES (3, 'OnTime Student', 'ontime@route.com', 'hash', 'STUDENT')");
                st.execute("INSERT INTO courses (id, title, description, course_level, status, instructor_id) VALUES (1, 'Mig Course', 'Desc', 'BEGINNER', 'PUBLISHED', 1)");
                st.execute("INSERT INTO cohorts (id, course_id, name, start_date, end_date, capacity, status) VALUES (1, 1, 'Mig Cohort', DATE '2027-01-01', DATE '2027-06-01', 20, 'IN_PROGRESS')");
                st.execute("INSERT INTO enrollments (id, student_id, cohort_id, status, final_grade) VALUES (1, 2, 1, 'PASSED', 88.50)");
                st.execute("INSERT INTO enrollments (id, student_id, cohort_id, status, final_grade) VALUES (2, 3, 1, 'ACTIVE', NULL)");
                st.execute("INSERT INTO assignments (id, cohort_id, title, description, max_score, due_at, late_policy) VALUES (1, 1, 'HW1', 'Desc', 100, TIMESTAMP '2027-05-01 23:59:00', 'FIXED_PENALTY')");
                st.execute("INSERT INTO submissions (id, assignment_id, student_id, content, is_late, score, final_score, status) VALUES (1, 1, 2, 'Late work', 1, 90.00, 81.00, 'GRADED')");
                st.execute("INSERT INTO submissions (id, assignment_id, student_id, content, is_late, score, final_score, status) VALUES (2, 1, 3, 'On-time work', 0, 95.00, 95.00, 'GRADED')");
                st.execute("INSERT INTO certificates (id, enrollment_id, verification_code, final_grade) VALUES (1, 1, 'MIG2027A', 88.50)");
            }

            // 2. Execute the actual V2 migration script (followed by V3 for current schema ddl-auto=validate) via sqlplus as SYSDBA
            Container.ExecResult execResult = oracle.execInContainer(
                    "sh", "-c",
                    "sqlplus -s \"sys/${ORACLE_PASSWORD}@//localhost:1521/FREEPDB1\" as sysdba <<'EOF'\n"
                            + "WHENEVER SQLERROR EXIT SQL.SQLCODE;\n"
                            + "@/tmp/V2__constraints_and_boolean_migration.sql\n"
                            + "@/tmp/V3__cohort_optimistic_locking_version.sql\n"
                            + "EXIT;\n"
                            + "EOF"
            );
            assertThat(execResult.getExitCode())
                    .as("V2 migration sqlplus output:\nSTDOUT:\n%s\nSTDERR:\n%s", execResult.getStdout(), execResult.getStderr())
                    .isZero();

            // 3. Boot real lms-service context with ddl-auto=validate against migrated Oracle DB
            try (ConfigurableApplicationContext ctx = new SpringApplicationBuilder(RouteLmsApplication.class)
                    .web(WebApplicationType.SERVLET)
                    .run(
                            "--spring.profiles.active=testcontainers",
                            "--server.port=0",
                            "--spring.datasource.url=" + oracle.getJdbcUrl(),
                            "--spring.datasource.username=lms",
                            "--spring.datasource.password=ChangeMeLmsPassword123",
                            "--spring.datasource.driver-class-name=oracle.jdbc.OracleDriver",
                            "--spring.jpa.hibernate.ddl-auto=validate",
                            "--spring.cache.type=simple"
                    )) {

                SubmissionRepository submissionRepo = ctx.getBean(SubmissionRepository.class);
                JdbcTemplate jdbc = ctx.getBean(JdbcTemplate.class);

                Submission lateSub = submissionRepo.findById(1L).orElseThrow();
                Submission onTimeSub = submissionRepo.findById(2L).orElseThrow();
                assertThat(lateSub.getLate()).isTrue();
                assertThat(onTimeSub.getLate()).isFalse();

                // Verify native BOOLEAN column type and new CHECK constraints
                String dataType = jdbc.queryForObject(
                        "SELECT data_type FROM user_tab_columns WHERE table_name = 'SUBMISSIONS' AND column_name = 'IS_LATE'",
                        String.class
                );
                assertThat(dataType).isEqualToIgnoringCase("BOOLEAN");

                List<String> constraints = jdbc.queryForList(
                        "SELECT constraint_name FROM user_constraints WHERE constraint_name IN ('CHK_ENROLLMENTS_FINAL_GRADE','CHK_SUBMISSIONS_SCORE','CHK_SUBMISSIONS_FINAL_SCORE','CHK_CERTIFICATES_FINAL_GRADE')",
                        String.class
                );
                assertThat(constraints).hasSize(4);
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
