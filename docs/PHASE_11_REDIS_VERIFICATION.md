# Route LMS — Phase 11 Redis Runtime & Cache Verification Report (Corrective Pass)

**Date:** 2026-12-28  
**Live Runtime:** Docker `redis:7-alpine` (`localhost:6379`) + live `lms-service:8080` (`dev` profile) + live Oracle 26ai (`localhost:1521/FREEPDB1`)

---

## 1. Live Application ↔ Redis Verification Results

Executed against running `lms-service:8080` connected to `redis:7-alpine`:

| Step | Action | Observed Result |
|---|---|---|
| 1 | `redis-cli PING` | `PONG` |
| 2 | `redis-cli FLUSHDB` + 1st `GET /api/v1/courses/1` (JWT) | `200 OK` (`Java 21 Fundamentals`) — cache miss loaded from Oracle |
| 3 | `redis-cli KEYS "courses::*"` | `courses::1` |
| 4 | `redis-cli TTL "courses::1"` | `600` (10-minute TTL verified) |
| 5 | 2nd `GET /api/v1/courses/1` (JWT) | `200 OK` (`Java 21 Fundamentals`) — served from Redis cache |
| 6 | `PUT /api/v1/courses/1` (Admin JWT) | `200 OK` (`COURSE_1_UPDATED=True`) |
| 7 | `redis-cli KEYS "courses::*"` after update | *(empty)* — `courses::1` evicted cleanly by `@CacheEvict` |

---

## 2. Automated Cache & Eviction Tests

`CourseQueryAndCacheIntegrationTest` (7/7 passing) also verifies:
- 0 SQL statements on second `getCourseDetails` call (`stats.getPrepareStatementCount() == 0`).
- Eviction on `updateCourse` and `addLesson`.
- Only non-sensitive `CourseDetailsResponse` DTOs are cached; no passwords, tokens, or PII are stored in Redis.
