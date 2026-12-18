# Route LMS Backend

Rest-only Learning Management System backend built with **Java 21**, **Spring Boot 3.4.x**, **Oracle Database Free**, and **Redis**.

## Repository Structure

```text
route-lms-backend/
├── lms-service/            # Core LMS microservice (Port 8080, Oracle schema: lms)
├── notification-service/   # Independent Notification microservice (Port 8081, Oracle schema: notify)
├── database/init/          # Oracle SQL initialization scripts (users, schemas, report view)
├── docs/                   # Implementation notes and architecture documentation
├── postman/                # Postman collections (upcoming)
├── .github/workflows/      # CI/CD workflows
├── docker-compose.yml      # Local multi-container stack (Oracle, Redis, LMS, Notification)
└── .env.example            # Environment variable template
```

## Services

| Service | Port | Database Schema | Responsibility |
| :--- | :--- | :--- | :--- |
| `lms-service` | `8080` | `LMS` | Users, courses, lessons, cohorts, enrollments, progress, assignments, submissions, grading, certificates, reports |
| `notification-service` | `8081` | `NOTIFY` | Asynchronous user notifications via internal HTTP events |

## Quick Build Verification

```bash
# LMS Service
cd lms-service
mvn clean compile
mvn test

# Notification Service
cd ../notification-service
mvn clean compile
mvn test
```

## Configuration

All secrets (database passwords, JWT secret, internal API key) are injected via environment variables. See `.env.example` for required variables.

## Course Catalog API (lms-service)

All course routes require a JWT (`Authorization: Bearer <token>`); the assignment marks none of them public. Role rules use `@PreAuthorize`; ownership ("course instructor or ADMIN") is checked in `CourseService`.

| Method | Path | Role | Description |
| :--- | :--- | :--- | :--- |
| POST | `/api/v1/courses` | INSTRUCTOR, ADMIN | Create a course. Starts as `DRAFT`; instructor = logged-in user. Tags sent as names, missing tags created. `201`, `400`, `409 COURSE_TITLE_EXISTS` |
| PUT | `/api/v1/courses/{id}` | Course instructor, ADMIN | Update title/description/level/tags. `409 COURSE_ARCHIVED` for archived courses |
| POST | `/api/v1/courses/{id}/lessons` | Course instructor, ADMIN | Add a lesson. `201`, `409 DUPLICATE_LESSON_ORDER` |
| PATCH | `/api/v1/courses/{id}/publish` | Course instructor, ADMIN | `DRAFT` with at least 1 lesson becomes `PUBLISHED`, else `409` |
| PATCH | `/api/v1/courses/{id}/archive` | Course instructor, ADMIN | `PUBLISHED` becomes `ARCHIVED`, else `409 INVALID_COURSE_STATE` |
| GET | `/api/v1/courses` | Any authenticated user | Published courses only. `q`, `level`, `tag`, `page` (0), `size` (10, max 50), `sort=title\|newest` (default `newest`) |
| GET | `/api/v1/courses/{id}` | Any authenticated user | Details with instructor name, tags, lessons by `orderIndex`. Non-published courses are visible only to their instructor or ADMIN (others get `404`) |

Create request example:

```json
{ "title": "Spring Boot Microservices", "description": "Build REST APIs", "level": "INTERMEDIATE", "tags": ["java", "spring"] }
```

List response (`data` inside the standard `ApiResponse` wrapper):

```json
{ "items": [ { "id": 1, "title": "Spring Boot Microservices", "level": "INTERMEDIATE", "status": "PUBLISHED", "instructorName": "..." } ],
  "page": 0, "size": 10, "totalItems": 1, "totalPages": 1 }
```

Notes: an ADMIN who creates a course becomes its instructor (the assignment says the instructor is the logged-in user). A `size` above 50 is capped at 50, and `size <= 0` falls back to 10. Tag names are stored lowercase and de-duplicated.

## N+1 Problem in Course Details

**What it is:** loading one entity, then running an extra query for every lazy association (or for every row in a list) when the code touches it.

**Why it happened here:** `Course.instructor`, `Course.tags`, and `Course.lessons` are all `LAZY`. A simple `findById` followed by mapping to the DTO ran 1 query for the course and then 1 more for each association. The course list had the same issue: one `users` query per course to read the instructor name.

**How it was fixed:**
- Details: `CourseRepository.findByIdWithInstructorAndTags` uses `JOIN FETCH` for the instructor and tags. Lessons are loaded by a second query, `findByCourseIdOrderByOrderIndexAsc`. Fetching tags and lessons in one join would multiply rows (tags × lessons, a Cartesian product), and Hibernate refuses to fetch two bag collections at once, so the fix uses 2 queries in total.
- Listing: `findAll(Specification, Pageable)` is overridden with `@EntityGraph(attributePaths = "instructor")`. Instructor is a to-one association, so SQL pagination still works (no in-memory collection paging).

Evidence comes from `CourseQueryAndCacheIntegrationTest`, which counts statements with Hibernate statistics and asserts them: naive details = 4 queries, optimized details = 2; naive list of 3 courses = 1 + 3, optimized = 1. The SQL below was copied from that test run without editing; it was captured on the **H2 test database**, not Oracle. Full output: [docs/evidence/n-plus-1-sql.log](docs/evidence/n-plus-1-sql.log).

Before (naive details, 4 statements):

```sql
select c1_0.id,c1_0.created_at,c1_0.description,c1_0.instructor_id,c1_0.course_level,c1_0.prerequisite_id,c1_0.status,c1_0.title,c1_0.updated_at from courses c1_0 where c1_0.id=?
select u1_0.id,u1_0.created_at,u1_0.email,u1_0.full_name,u1_0.password,u1_0.phone,u1_0.role from users u1_0 where u1_0.id=?
select t1_0.course_id,t1_1.id,t1_1.name from course_tags t1_0 join tags t1_1 on t1_1.id=t1_0.tag_id where t1_0.course_id=?
select l1_0.course_id,l1_0.id,l1_0.content,l1_0.duration_minutes,l1_0.order_index,l1_0.title from lessons l1_0 where l1_0.course_id=? order by l1_0.order_index
```

After (optimized details, 2 statements):

```sql
select distinct c1_0.id,c1_0.created_at,c1_0.description,c1_0.instructor_id,i1_0.id,i1_0.created_at,i1_0.email,i1_0.full_name,i1_0.password,i1_0.phone,i1_0.role,c1_0.course_level,c1_0.prerequisite_id,c1_0.status,t1_0.course_id,t1_1.id,t1_1.name,c1_0.title,c1_0.updated_at from courses c1_0 join users i1_0 on i1_0.id=c1_0.instructor_id left join course_tags t1_0 on c1_0.id=t1_0.course_id left join tags t1_1 on t1_1.id=t1_0.tag_id where c1_0.id=?
select l1_0.id,l1_0.content,l1_0.course_id,l1_0.duration_minutes,l1_0.order_index,l1_0.title from lessons l1_0 join courses c1_0 on c1_0.id=l1_0.course_id where c1_0.id=? order by l1_0.order_index
```

## Redis Cache for Course Details

- Cache name `courses`, TTL 10 minutes, JSON values (`CacheConfig`). Key = course id.
- `@Cacheable(value = "courses", key = "#id")` on `CourseCacheService.getCourseDetails`. It lives in a separate bean so the Spring proxy is used, because self-invocation would skip the cache.
- `@CacheEvict(value = "courses", key = "#id")` runs after update, publish, archive, and add-lesson, using the same key.
- **Why details and not the list:** details are read often and change rarely, and one key per course makes eviction exact. The list depends on `q`, `level`, `tag`, `page`, `size`, and `sort`, so it would need many keys. Any course change could make any of those pages stale, and correct eviction would be complex.

**Verification status:** `CourseQueryAndCacheIntegrationTest` asserts that the second details call runs **0 SQL statements** and that update and add-lesson evict the entry so the next read returns fresh data. These tests run with `spring.cache.type=simple` (test profile only), because no Redis server was available on the build machine. They prove the annotations and key strategy, **not** the Redis serialization or TTL. Redis-backed behavior has not yet been verified against a live Redis instance.

## Why disabling CSRF is safe

The API is stateless and authenticates with a `Bearer` token in the `Authorization` header, not with cookies. A cross-site page cannot make the browser attach that header automatically, so the forged-request attack that CSRF protection prevents does not apply.

