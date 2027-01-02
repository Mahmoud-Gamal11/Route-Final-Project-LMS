package com.route.lms.testcontainers;

import com.route.lms.RouteLmsApplication;
import com.route.lms.cohort.entity.Cohort;
import com.route.lms.cohort.entity.CohortStatus;
import com.route.lms.cohort.repository.CohortRepository;
import com.route.lms.course.entity.Course;
import com.route.lms.course.repository.CourseRepository;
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
import java.time.LocalDate;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies {@code database/migrations/V3__cohort_optimistic_locking_version.sql}
 * on a throwaway Oracle 23ai Free container initialized with the pre-V3 {@code main}
 * ({@code 46d3e24}) schema containing existing cohort rows, then boots {@code lms-service}
 * with {@code spring.jpa.hibernate.ddl-auto=validate}.
 */
class OracleV3MigrationIT {

    @Test
    void v3MigrationAddsCohortVersionColumnPreservesRowsAndPassesDdlAutoValidate() throws Exception {
        try (OracleContainer oracle = new OracleContainer(DockerImageName.parse("gvenzl/oracle-free:23-slim-faststart"))
                .withCopyFileToContainer(
                        MountableFile.forHostPath(resolveRepoFile("database/init/01-create-users.sql")),
                        "/container-entrypoint-initdb.d/01-create-users.sql"
                )
                .withCopyFileToContainer(
                        MountableFile.forClasspathResource("sql/v2-pre-version-lms-schema.sql"),
                        "/container-entrypoint-initdb.d/02-lms-schema.sql"
                )
                .withCopyFileToContainer(
                        MountableFile.forHostPath(resolveRepoFile("database/init/03-notification-schema.sql")),
                        "/container-entrypoint-initdb.d/03-notification-schema.sql"
                )
                .withCopyFileToContainer(
                        MountableFile.forHostPath(resolveRepoFile("database/init/04-report-view.sql")),
                        "/container-entrypoint-initdb.d/04-report-view.sql"
                )
                .withCopyFileToContainer(
                        MountableFile.forHostPath(resolveRepoFile("database/migrations/V3__cohort_optimistic_locking_version.sql")),
                        "/tmp/V3__cohort_optimistic_locking_version.sql"
                )
                .withStartupTimeout(Duration.ofMinutes(3))) {

            oracle.start();

            // 1. Seed existing cohorts in pre-V3 schema (no VERSION column yet)
            try (Connection conn = DriverManager.getConnection(oracle.getJdbcUrl(), "lms", "ChangeMeLmsPassword123");
                 Statement st = conn.createStatement()) {
                st.execute("INSERT INTO users (full_name, email, password, role) VALUES ('V3 Inst', 'v3-inst@route.com', 'hash', 'INSTRUCTOR')");
                st.execute("INSERT INTO courses (title, description, course_level, status, instructor_id) "
                        + "VALUES ('V3 Course', 'Desc', 'BEGINNER', 'PUBLISHED', (SELECT id FROM users WHERE email = 'v3-inst@route.com'))");
                st.execute("INSERT INTO cohorts (course_id, name, start_date, end_date, capacity, status) "
                        + "VALUES ((SELECT id FROM courses WHERE title = 'V3 Course'), 'Existing Cohort A', DATE '2027-01-01', DATE '2027-06-01', 25, 'OPEN')");
                st.execute("INSERT INTO cohorts (course_id, name, start_date, end_date, capacity, status) "
                        + "VALUES ((SELECT id FROM courses WHERE title = 'V3 Course'), 'Existing Cohort B', DATE '2027-02-01', DATE '2027-07-01', 40, 'IN_PROGRESS')");
            }

            // 2. Execute V3 migration via sqlplus as SYSDBA
            Container.ExecResult execResult = oracle.execInContainer(
                    "sh", "-c",
                    "sqlplus -s \"sys/${ORACLE_PASSWORD}@//localhost:1521/FREEPDB1\" as sysdba <<'EOF'\n"
                            + "WHENEVER SQLERROR EXIT SQL.SQLCODE;\n"
                            + "@/tmp/V3__cohort_optimistic_locking_version.sql\n"
                            + "EXIT;\n"
                            + "EOF"
            );
            assertThat(execResult.getExitCode())
                    .as("V3 migration sqlplus output:\nSTDOUT:\n%s\nSTDERR:\n%s", execResult.getStdout(), execResult.getStderr())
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

                CohortRepository cohortRepo = ctx.getBean(CohortRepository.class);
                CourseRepository courseRepo = ctx.getBean(CourseRepository.class);
                JdbcTemplate jdbc = ctx.getBean(JdbcTemplate.class);

                // Verify Oracle column metadata: NUMBER(19), NOT NULL
                Map<String, Object> colMeta = jdbc.queryForMap(
                        "SELECT data_type, data_precision, nullable FROM user_tab_columns "
                                + "WHERE table_name = 'COHORTS' AND column_name = 'VERSION'"
                );
                assertThat(colMeta.get("DATA_TYPE").toString()).isEqualToIgnoringCase("NUMBER");
                assertThat(((Number) colMeta.get("DATA_PRECISION")).intValue()).isEqualTo(19);
                assertThat(colMeta.get("NULLABLE").toString()).isEqualToIgnoringCase("N");

                // Verify existing cohorts preserved with initial version = 0
                var existing = cohortRepo.findAll();
                assertThat(existing).hasSize(2);
                assertThat(existing).allSatisfy(c -> assertThat(c.getVersion()).isZero());
                assertThat(existing).extracting(Cohort::getName)
                        .containsExactlyInAnyOrder("Existing Cohort A", "Existing Cohort B");

                // Verify newly inserted cohort receives initial version = 0
                Course course = courseRepo.findAll().get(0);
                Cohort created = new Cohort();
                created.setCourse(course);
                created.setName("New Post-V3 Cohort");
                created.setStartDate(LocalDate.of(2027, 8, 1));
                created.setEndDate(LocalDate.of(2027, 12, 1));
                created.setCapacity(15);
                created.setStatus(CohortStatus.OPEN);
                created = cohortRepo.saveAndFlush(created);
                assertThat(created.getVersion()).isZero();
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
