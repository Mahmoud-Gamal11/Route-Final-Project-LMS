# Route LMS — Phase 11 Docker Compose & Deployment Report (Corrective Pass)

**Date:** 2026-12-28  
**Files Audited:** `docker-compose.yml`, `lms-service/Dockerfile`, `notification-service/Dockerfile`, `.github/workflows/ci.yml`, `.env.example`

---

## 1. Docker & Compose Verification

- **Docker Engine / Compose:** Docker `29.10.2`, Docker Compose `v5.8.1`.
- **`docker compose config --quiet`:** `EXIT=0` (valid).
- **Multi-stage Non-Root Dockerfiles:** Both `lms-service/Dockerfile` and `notification-service/Dockerfile` build with `maven:3.9.9-eclipse-temurin-21` and run on `eclipse-temurin:21-jre-alpine` as non-root `USER app`.
- **Docker Image Builds:** Verified in GitHub Actions CI (`build-lms-service` and `build-notification-service`).
- **Live Inter-Service Runtime Verification:** Executed live `lms-service:8080` + `notification-service:8081` + Docker `redis:7-alpine:6379` + local Oracle 26ai `:1521` together:
  - Both services passed `ddl-auto=validate`.
  - `POST /internal/notifications` without `X-Internal-Key` returned `401`.
  - Student enrollment triggered `EnrollmentConfirmedListener` (`AFTER_COMMIT`) → `NotificationClient` (`virtual-59`) → HTTP dispatch to `notification-service:8081` (`Dispatched ENROLLMENT_CONFIRMED notification for referenceId=1`) → persisted in `NOTIFY.NOTIFICATIONS`.

---

## 2. Port 1521 Conflict & Cloud Deployment Blocker (Honest Disclosure)

- **Local `docker compose up` Full Stack:** Not started locally because the owner's Windows Oracle AI Database 26ai Free service actively occupies host port `1521` (preserved untouched per owner instruction). On any clean Docker host (or by overriding the host port mapping), run `docker compose up --build -d`.
- **Cloud Deployment & Public Swagger URL (Task 13, PDF p. 14):** **NOT DEPLOYED** — no cloud VM (Oracle Cloud / AWS EC2) or hosting credentials exist in this environment. No public Swagger URL is fabricated.

### Reproducible Cloud Deployment Steps (4 GB+ RAM Server)
```bash
git clone https://github.com/Mahmoud-Gamal11/Route-Final-Project-LMS.git
cd Route-Final-Project-LMS
cp .env.example .env
# Edit .env with strong ORACLE_SYS_PASSWORD, LMS_DB_PASSWORD, NOTIFY_DB_PASSWORD,
# JWT_SECRET (>= 32 chars), INTERNAL_API_KEY, and SPRING_PROFILES_ACTIVE=prod
docker compose up --build -d
docker compose ps
# Public Swagger UIs (expose 8080/8081 via firewall; keep 1521 and 6379 private):
# http://<SERVER_IP>:8080/swagger-ui.html
# http://<SERVER_IP>:8081/swagger-ui.html
```
