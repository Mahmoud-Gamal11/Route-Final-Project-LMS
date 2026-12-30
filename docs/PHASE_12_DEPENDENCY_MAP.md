# Route LMS — Phase 12 Dependency Map & Version Compatibility

**Date:** 2026-12-30  
**Current Platform Baseline:** Java 21 (Temurin 21), Spring Boot `3.4.5`, Maven `3.9.x`, Oracle JDBC `ojdbc11` (`23.5.0.24.07`), `jjwt 0.12.6`, `springdoc 2.8.5`

---

## 1. Inter-Bonus Dependency Graph

```mermaid
flowchart TD
    B7["12.1 Bonus 7: Testcontainers (Oracle + Redis)"] --> B5["12.2 Bonus 5: Last-Seat @Version Concurrency"]
    B7 --> B6["12.3 Bonus 6: Email Notifications (MailHog)"]
    B7 --> B4["12.4 Bonus 4: AI Assistant (Spring AI)"]
    B7 --> B3["12.5 Bonus 3: Separate Auth Service (:8083)"]
    B3 --> B2["12.6 Bonus 2: Refresh Tokens (in Auth Service)"]
    B3 --> B1["12.7 Bonus 1: API Gateway"]
    B4 --> B1
    B6 --> B1
    B2 --> B1
    B5 --> B8["12.8 Final Integration & Acceptance"]
    B1 --> B8
```

### Technical Justification for Execution Order
1. **12.1 Testcontainers first:** Unlocks real Oracle 23ai + Redis 7 integration tests in CI *before* adding complex concurrency (12.2) and multi-schema auth migration (12.5).
2. **12.2 Last-Seat Protection second:** Self-contained inside `lms-service`; immediately proven with real concurrent Oracle transactions via 12.1 Testcontainers (H2 locking semantics differ from Oracle).
3. **12.3 Email Notifications third:** Self-contained inside `notification-service` (+ `recipientEmail` field on LMS wire events); low risk, no new microservice.
4. **12.4 AI Assistant fourth:** Adds `assistant-service` (:8082) cleanly without touching authentication; establishes Redis rate-limiting (10/hr) and `Semaphore(5)` parallel AI calls.
5. **12.5 Auth Service fifth (before Refresh Tokens & Gateway):** Moving auth out of `lms-service` *before* building Refresh Tokens avoids building Refresh Tokens twice (once in LMS, then migrating them to Auth Service).
6. **12.6 Refresh Tokens sixth:** Built directly in its final permanent home (`auth-service`, `AUTH` schema).
7. **12.7 API Gateway seventh:** Built last so every route (`/api/v1/auth/**`, `/api/v1/notifications/**`, `/api/**`) and every service container (`auth-service`, `lms-service`, `notification-service`, `assistant-service`) already exists with final contracts.
8. **12.8 Final Integration & Acceptance:** End-to-end validation of all 5 services + Oracle + Redis + MailHog through the single Gateway entry point.

---

## 2. Spring Boot 3.4.5 Dependency & BOM Compatibility Matrix

> **Audit Rule:** No `pom.xml` files were modified in Phase 12.0. The versions below are verified for compatibility with **Spring Boot `3.4.5` + Java 21**.

| Bonus | Module | Artifact / BOM | Compatible Version (Boot 3.4.5) | Notes & Reference |
|---|---|---|---|---|
| **B1** | `api-gateway` | `org.springframework.cloud:spring-cloud-dependencies` (BOM) + `spring-cloud-starter-gateway` (Reactive WebFlux) | **`2024.0.1`** (Moorgate) | Official Spring Cloud 2024.0.x release train targets Spring Boot 3.4.x (`spring.io/projects/spring-cloud`). Do NOT mix `spring-boot-starter-web` with reactive Gateway. |
| **B2** | `auth-service` | `spring-boot-starter-data-jpa`, `jjwt 0.12.6` | Managed by Boot `3.4.5` / `0.12.6` | Matches existing `lms-service` & `notification-service` JWT stack identically. |
| **B3** | `auth-service` | `spring-boot-starter-web`, `spring-boot-starter-security`, `spring-boot-starter-data-jpa`, `ojdbc11`, `jjwt 0.12.6`, `springdoc 2.8.5` | Managed by Boot `3.4.5` | Zero new third-party dependencies beyond existing project stack. |
| **B4** | `assistant-service` | `org.springframework.ai:spring-ai-bom` + `spring-ai-starter-model-openai` / `spring-ai-starter-model-ollama` / Gemini OpenAI-compatible or Vertex starter | **`1.0.0`** (GA, targets Spring Boot 3.4.x) | Verify exact artifact IDs (`spring-ai-starter-model-*`) against Maven Central during 12.4; pin BOM in `dependencyManagement`. |
| **B5** | `lms-service` | Jakarta Persistence `@Version` + `LockModeType.OPTIMISTIC_FORCE_INCREMENT` | Managed by Boot `3.4.5` (Hibernate `6.6.13.Final`) | Zero new dependencies required. |
| **B6** | `notification-service` | `org.springframework.boot:spring-boot-starter-mail` | Managed by Boot `3.4.5` | Uses Jakarta Mail (`angus-mail`); MailHog Docker image `mailhog/mailhog:v1.0.1` (or `axllent/mailpit` if ARM/amd64 compatibility needed — default `mailhog/mailhog:latest` per PDF p. 15). |
| **B7** | `lms-service`, `notification-service` | `org.springframework.boot:spring-boot-testcontainers`, `org.testcontainers:junit-jupiter`, `org.testcontainers:oracle-free` | Managed by Boot `3.4.5` (Testcontainers `1.20.x`) | Uses `gvenzl/oracle-free:23-slim-faststart` and `redis:7-alpine` (`GenericContainer`). |
