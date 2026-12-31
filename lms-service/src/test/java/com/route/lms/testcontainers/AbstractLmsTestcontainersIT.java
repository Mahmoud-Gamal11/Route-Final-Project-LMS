package com.route.lms.testcontainers;

import com.route.lms.assignment.repository.AssignmentRepository;
import com.route.lms.certificate.repository.CertificateRepository;
import com.route.lms.cohort.repository.CohortRepository;
import com.route.lms.course.repository.CourseRepository;
import com.route.lms.enrollment.repository.EnrollmentRepository;
import com.route.lms.lesson.repository.LessonRepository;
import com.route.lms.progress.repository.LessonProgressRepository;
import com.route.lms.submission.repository.SubmissionRepository;
import com.route.lms.tag.repository.TagRepository;
import com.route.lms.user.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.oracle.OracleContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;

/**
 * Shared singleton Oracle 23ai Free + Redis 7 Testcontainers base class for lms-service.
 * <p>
 * Initializes the real LMS Oracle schema using the repository's actual SQL scripts
 * ({@code 01-create-users.sql}, {@code 02-lms-schema.sql}, {@code 04-report-view.sql})
 * and runs Spring Boot with {@code spring.jpa.hibernate.ddl-auto=validate}.
 */
@SpringBootTest
@ActiveProfiles("testcontainers")
public abstract class AbstractLmsTestcontainersIT {

    public static final String ORACLE_IMAGE = "gvenzl/oracle-free:23-slim-faststart";
    public static final String REDIS_IMAGE = "redis:7-alpine";

    protected static final OracleContainer ORACLE = new OracleContainer(DockerImageName.parse(ORACLE_IMAGE))
            .withCopyFileToContainer(
                    MountableFile.forHostPath(resolveInitScript("01-create-users.sql")),
                    "/container-entrypoint-initdb.d/01-create-users.sql"
            )
            .withCopyFileToContainer(
                    MountableFile.forHostPath(resolveInitScript("02-lms-schema.sql")),
                    "/container-entrypoint-initdb.d/02-lms-schema.sql"
            )
            .withCopyFileToContainer(
                    MountableFile.forHostPath(resolveInitScript("04-report-view.sql")),
                    "/container-entrypoint-initdb.d/04-report-view.sql"
            )
            .withStartupTimeout(Duration.ofMinutes(3));

    @SuppressWarnings("resource")
    protected static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse(REDIS_IMAGE))
            .withExposedPorts(6379)
            .withStartupTimeout(Duration.ofMinutes(1));

    static {
        ORACLE.start();
        REDIS.start();
    }

    @Autowired protected CertificateRepository certificateRepository;
    @Autowired protected SubmissionRepository submissionRepository;
    @Autowired protected AssignmentRepository assignmentRepository;
    @Autowired protected LessonProgressRepository lessonProgressRepository;
    @Autowired protected EnrollmentRepository enrollmentRepository;
    @Autowired protected CohortRepository cohortRepository;
    @Autowired protected LessonRepository lessonRepository;
    @Autowired protected CourseRepository courseRepository;
    @Autowired protected TagRepository tagRepository;
    @Autowired protected UserRepository userRepository;

    @DynamicPropertySource
    static void registerContainerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", ORACLE::getJdbcUrl);
        registry.add("spring.datasource.username", () -> "lms");
        registry.add("spring.datasource.password", () -> "ChangeMeLmsPassword123");
        registry.add("spring.datasource.driver-class-name", () -> "oracle.jdbc.OracleDriver");
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
    }

    protected void cleanDatabase() {
        certificateRepository.deleteAll();
        submissionRepository.deleteAll();
        assignmentRepository.deleteAll();
        lessonProgressRepository.deleteAll();
        enrollmentRepository.deleteAll();
        cohortRepository.deleteAll();
        lessonRepository.deleteAll();
        courseRepository.deleteAll();
        tagRepository.deleteAll();
        userRepository.deleteAll();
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
