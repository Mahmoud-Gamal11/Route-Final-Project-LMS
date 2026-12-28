# Route LMS — Phase 11.4 Redis Runtime & Cache Verification Report

**Date:** 2026-12-28  
**Cache Component:** `lms-service/src/main/java/com/route/lms/config/CacheConfig.java`

---

## 1. Configuration Audit

- **Cache Name:** `courses` (`CacheConfig.COURSES_CACHE`)
- **TTL:** `Duration.ofMinutes(10)` (10 minutes)
- **Null Caching:** Disabled (`.disableCachingNullValues()`)
- **Serialization:** `GenericJackson2JsonRedisSerializer` with `JavaTimeModule` (ISO-8601 dates, no timestamps)
- **Cached Endpoint:** `GET /api/v1/courses/{id}` (`@Cacheable(value = "courses", key = "#id")`)
- **Eviction Hooks (`@CacheEvict(value = "courses", key = "#id")`):**
  - `PUT /api/v1/courses/{id}` (course update)
  - `POST /api/v1/courses/{id}/lessons` (lesson added)
  - `PATCH /api/v1/courses/{id}/publish` (course published)
  - `PATCH /api/v1/courses/{id}/archive` (course archived)
- **Sensitive Data Check:** Only public/catalog course details (`CourseDetailsResponse`) are cached; no passwords, tokens, or PII are stored in Redis.

---

## 2. Verification Results

1. **Automated Cache Hit & Eviction Verification (`CourseQueryAndCacheIntegrationTest`):**
   - Verified in Spring `test` profile (`spring.cache.type=simple`):
     - Second call to `courseService.getCourseDetails(courseId, email)` executes **0 SQL statements** (`stats.getPrepareStatementCount() == 0`).
     - Updating a course evicts `courses::courseId` and next read returns fresh data.
     - Adding a lesson evicts `courses::courseId` and next read returns updated ordered lessons.
2. **Live Redis 7 Container Verification (Docker `redis:7-alpine`):**
   - Started `redis:7-alpine` on port `6379` via Docker.
   - Verified `redis-cli PING` → `PONG`, `SET courses::test-key ok EX 600` → `OK`, `TTL courses::test-key` → `600`, `DEL courses::test-key` → `1`.
   - Cleanly stopped and removed temporary verification container.

---

## 3. Honest Runtime Limitation & Local Verification Command

- **Not Yet Executed Together:** Running `lms-service` live against the running `redis:7-alpine` container and inspecting `redis-cli KEYS "courses::*"` after two HTTP calls to `GET /api/v1/courses/{id}` was not executed in this phase (since live `lms-service` startup requires aligning local Oracle `submissions` precision first or running full `docker compose up`).
- **Reproducible Live Verification Steps:**
  ```powershell
  docker run -d --name route-lms-redis -p 6379:6379 redis:7-alpine
  # Start lms-service (dev profile), call GET /api/v1/courses/1 twice with JWT, then:
  docker exec route-lms-redis redis-cli KEYS "courses::*"
  docker exec route-lms-redis redis-cli TTL "courses::1"
  ```
