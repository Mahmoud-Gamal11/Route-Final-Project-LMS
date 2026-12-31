package com.route.lms.testcontainers;

import com.route.lms.course.dto.CourseDetailsResponse;
import com.route.lms.course.dto.UpdateCourseRequest;
import com.route.lms.course.entity.Course;
import com.route.lms.course.entity.CourseLevel;
import com.route.lms.course.entity.CourseStatus;
import com.route.lms.course.service.CourseCacheService;
import com.route.lms.course.service.CourseService;
import com.route.lms.lesson.dto.CreateLessonRequest;
import com.route.lms.lesson.entity.Lesson;
import com.route.lms.tag.entity.Tag;
import com.route.lms.user.entity.Role;
import com.route.lms.user.entity.User;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Real Redis 7 Testcontainers integration tests for lms-service caching.
 * Verifies cache miss/population, zero-SQL cache hit with real Jackson JSON serialization,
 * eviction on course mutations, TTL expiration, and behavior on Redis outage + recovery.
 */
class RedisCacheIntegrationIT extends AbstractLmsTestcontainersIT {

    @Autowired private CourseService courseService;
    @Autowired private CourseCacheService courseCacheService;
    @Autowired private StringRedisTemplate stringRedisTemplate;
    @Autowired private EntityManagerFactory emf;
    @Autowired private TransactionTemplate transactionTemplate;

    private Statistics stats;
    private Long courseId;
    private String ownerEmail;
    private String cacheKey;

    @BeforeEach
    void setUp() {
        flushRedis();
        cleanDatabase();
        stats = emf.unwrap(SessionFactory.class).getStatistics();

        ownerEmail = "redis-inst@route.com";
        User instructor = new User();
        instructor.setFullName("Redis Instructor");
        instructor.setEmail(ownerEmail);
        instructor.setPassword("$2a$10$abcdefghijklmnopqrstuuMZ9w3yJ8f7O0lWqR0XyZ1abcdEfGhi");
        instructor.setRole(Role.INSTRUCTOR);
        instructor = userRepository.saveAndFlush(instructor);

        Tag redisTag = tagRepository.saveAndFlush(new Tag("redis"));
        Tag springTag = tagRepository.saveAndFlush(new Tag("spring"));

        Course course = new Course();
        course.setTitle("Redis Caching Course");
        course.setDescription("Real Redis Testcontainers integration course");
        course.setLevel(CourseLevel.INTERMEDIATE);
        course.setStatus(CourseStatus.PUBLISHED);
        course.setInstructor(instructor);
        course.setTags(new HashSet<>(Set.of(redisTag, springTag)));
        course = courseRepository.saveAndFlush(course);
        courseId = course.getId();
        cacheKey = "courses::" + courseId;

        Lesson lesson = new Lesson();
        lesson.setCourse(course);
        lesson.setTitle("Intro to Redis");
        lesson.setContent("Lesson content");
        lesson.setOrderIndex(1);
        lesson.setDurationMinutes(25);
        lessonRepository.saveAndFlush(lesson);
    }

    @AfterEach
    void tearDown() {
        flushRedis();
        cleanDatabase();
    }

    @Test
    void cacheMissPopulatesRedisAndCacheHitExecutesZeroSqlWithRealJsonSerialization() {
        assertThat(stringRedisTemplate.hasKey(cacheKey)).isFalse();

        stats.clear();
        CourseDetailsResponse first = courseService.getCourseDetails(courseId, ownerEmail);
        long firstCallStatements = stats.getPrepareStatementCount();
        assertThat(firstCallStatements).isGreaterThan(0);

        // Verify key is actually present in real Redis with valid JSON and configured ~10m TTL
        assertThat(stringRedisTemplate.hasKey(cacheKey)).isTrue();
        String rawJson = stringRedisTemplate.opsForValue().get(cacheKey);
        assertThat(rawJson).isNotBlank().contains("Redis Caching Course");
        Long ttlSeconds = stringRedisTemplate.getExpire(cacheKey, TimeUnit.SECONDS);
        assertThat(ttlSeconds).isNotNull().isPositive().isLessThanOrEqualTo(600L);

        // Second call to CourseCacheService must be served from Redis with 0 SQL statements and full record deserialization
        stats.clear();
        CourseDetailsResponse second = courseCacheService.getCourseDetails(courseId);
        assertThat(stats.getPrepareStatementCount()).isZero();
        assertThat(second).isEqualTo(first);
        assertThat(second.tags()).containsExactlyInAnyOrder("redis", "spring");
        assertThat(second.lessons()).hasSize(1);
        assertThat(second.createdAt()).isNotNull();
    }

    @Test
    void courseMutationsEvictRealRedisCacheKey() {
        courseService.getCourseDetails(courseId, ownerEmail);
        assertThat(stringRedisTemplate.hasKey(cacheKey)).isTrue();

        // Update evicts
        courseService.updateCourse(
                courseId,
                new UpdateCourseRequest("Redis Caching Updated", "Updated desc", CourseLevel.ADVANCED, List.of("redis")),
                ownerEmail
        );
        assertThat(stringRedisTemplate.hasKey(cacheKey)).isFalse();

        CourseDetailsResponse afterUpdate = courseService.getCourseDetails(courseId, ownerEmail);
        assertThat(afterUpdate.title()).isEqualTo("Redis Caching Updated");
        assertThat(stringRedisTemplate.hasKey(cacheKey)).isTrue();

        // Add lesson evicts
        courseService.addLesson(courseId, new CreateLessonRequest("Lesson 2", "Content 2", 2, 30), ownerEmail);
        assertThat(stringRedisTemplate.hasKey(cacheKey)).isFalse();

        CourseDetailsResponse afterLesson = courseService.getCourseDetails(courseId, ownerEmail);
        assertThat(afterLesson.lessons()).hasSize(2);
        assertThat(stringRedisTemplate.hasKey(cacheKey)).isTrue();

        // Archive evicts
        courseService.archiveCourse(courseId, ownerEmail);
        assertThat(stringRedisTemplate.hasKey(cacheKey)).isFalse();
    }

    @Test
    void rolledBackTransactionDoesNotEvictValidCachedDataInRedis() {
        courseService.getCourseDetails(courseId, ownerEmail);
        assertThat(stringRedisTemplate.hasKey(cacheKey)).isTrue();

        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
            courseService.updateCourse(
                    courseId,
                    new UpdateCourseRequest("Rolled Back Title", "Desc", CourseLevel.ADVANCED, List.of("redis")),
                    ownerEmail
            );
            throw new IllegalStateException("Force rollback after cache evict call");
        })).isInstanceOf(IllegalStateException.class);

        // Transaction-aware RedisCacheManager must NOT have evicted the key on rollback
        assertThat(stringRedisTemplate.hasKey(cacheKey)).isTrue();
        CourseDetailsResponse stillOriginal = courseCacheService.getCourseDetails(courseId);
        assertThat(stillOriginal.title()).isEqualTo("Redis Caching Course");
    }

    @Test
    void ttlExpirationCausesCacheMissAndRepopulation() {
        courseService.getCourseDetails(courseId, ownerEmail);
        assertThat(stringRedisTemplate.hasKey(cacheKey)).isTrue();

        // Shorten TTL directly on the real Redis key for deterministic expiration testing
        Boolean expireSet = stringRedisTemplate.expire(cacheKey, Duration.ofMillis(250));
        assertThat(expireSet).isTrue();

        awaitCondition(() -> Boolean.FALSE.equals(stringRedisTemplate.hasKey(cacheKey)), Duration.ofSeconds(5));

        stats.clear();
        CourseDetailsResponse repopulated = courseService.getCourseDetails(courseId, ownerEmail);
        assertThat(stats.getPrepareStatementCount()).isGreaterThan(0);
        assertThat(repopulated.title()).isEqualTo("Redis Caching Course");
        assertThat(stringRedisTemplate.hasKey(cacheKey)).isTrue();
        Long refreshedTtl = stringRedisTemplate.getExpire(cacheKey, TimeUnit.SECONDS);
        assertThat(refreshedTtl).isNotNull().isGreaterThan(500L);
    }

    @Test
    void redisOutageFailsPredictablyAndRecoversWhenRedisReturns() {
        courseService.getCourseDetails(courseId, ownerEmail);
        assertThat(stringRedisTemplate.hasKey(cacheKey)).isTrue();

        // Pause the real Redis container to simulate network/Redis unavailability on the same mapped port
        REDIS.getDockerClient().pauseContainerCmd(REDIS.getContainerId()).exec();
        try {
            assertThatThrownBy(() -> courseCacheService.getCourseDetails(courseId))
                    .isInstanceOf(DataAccessException.class);
        } finally {
            REDIS.getDockerClient().unpauseContainerCmd(REDIS.getContainerId()).exec();
        }

        // Wait until Redis responds to PING again, then verify automatic client recovery
        awaitCondition(this::isRedisResponsive, Duration.ofSeconds(10));

        CourseDetailsResponse recovered = courseService.getCourseDetails(courseId, ownerEmail);
        assertThat(recovered.title()).isEqualTo("Redis Caching Course");

        stats.clear();
        CourseDetailsResponse cachedAgain = courseCacheService.getCourseDetails(courseId);
        assertThat(stats.getPrepareStatementCount()).isZero();
        assertThat(cachedAgain).isEqualTo(recovered);
    }

    private void flushRedis() {
        try {
            stringRedisTemplate.execute((RedisConnection connection) -> {
                connection.serverCommands().flushDb();
                return null;
            });
        } catch (Exception ignored) {
            // Safe guard during cleanup
        }
    }

    private boolean isRedisResponsive() {
        try {
            String pong = stringRedisTemplate.execute((RedisConnection connection) -> connection.ping());
            return "PONG".equalsIgnoreCase(pong);
        } catch (Exception ex) {
            return false;
        }
    }

    private void awaitCondition(java.util.function.BooleanSupplier condition, Duration timeout) {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError("Interrupted while awaiting condition", e);
            }
        }
        assertThat(condition.getAsBoolean()).as("Condition not met within " + timeout).isTrue();
    }
}
