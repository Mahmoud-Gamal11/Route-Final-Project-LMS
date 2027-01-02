# Route LMS — Production Cloud Deployment Guide

This guide documents the exact, reproducible steps to deploy **Route LMS** (`lms-service` + `notification-service` + Oracle 23ai Free + Redis 7) on a Linux server with **at least 4 GB RAM** (8 GB RAM recommended for Oracle Free + JVM headroom).

> **Important:** No cloud server has been provisioned yet, and no credentials or public Swagger URLs are invented in this repository. Fill in real, strong secrets on the target server only—never commit `.env` to Git.

---

## 1. Server Prerequisites

- **OS:** Ubuntu 22.04 / 24.04 LTS (x86_64 / amd64)
- **RAM:** Minimum **4 GB** (add 2 GB swap if on a 4 GB instance)
- **Disk:** Minimum **20 GB** free space
- **Open Firewall Ports:**
  - `22/tcp` (SSH, restricted to your IP)
  - `8080/tcp` (`lms-service` API & public Swagger UI) — or `80/443` behind a reverse proxy (Nginx/Caddy)
  - `8081/tcp` (`notification-service` API & Swagger UI, if exposed directly)
  - **Do NOT expose** `1521` (Oracle) or `6379` (Redis) publicly — `docker-compose.yml` binds both strictly to `127.0.0.1`.

---

## 2. Install Docker Engine & Docker Compose

```bash
sudo apt-get update
sudo apt-get install -y ca-certificates curl gnupg
sudo install -m 0755 -d /etc/apt/keyrings
curl -fsSL https://download.docker.com/linux/ubuntu/gpg | sudo gpg --dearmor -o /etc/apt/keyrings/docker.gpg
sudo chmod a+r /etc/apt/keyrings/docker.gpg
echo \
  "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.gpg] https://download.docker.com/linux/ubuntu \
  $(. /etc/os-release && echo "$VERSION_CODENAME") stable" | \
  sudo tee /etc/apt/sources.list.d/docker.list > /dev/null
sudo apt-get update
sudo apt-get install -y docker-ce docker-ce-cli containerd.io docker-compose-plugin
sudo usermod -aG docker "$USER"
newgrp docker
docker --version && docker compose version
```

---

## 3. Clone the Repository

```bash
git clone https://github.com/Mahmoud-Gamal11/Route-Final-Project-LMS.git
cd Route-Final-Project-LMS
```

---

## 4. Configure Production `.env`

Copy `.env.example` to `.env` and replace **every** placeholder with strong, unique production credentials:

```bash
cp .env.example .env
chmod 600 .env
```

Generate strong secrets:
```bash
# Base64-encoded 256-bit JWT secret:
openssl rand -base64 32

# Internal service-to-service API key:
openssl rand -hex 32
```

Set the required production values in `.env`:

```dotenv
SPRING_PROFILES_ACTIVE=prod

ORACLE_SYS_PASSWORD=<strong-sys-password>
ORACLE_PDB=FREEPDB1

LMS_DB_USER=lms
LMS_DB_PASSWORD=<strong-lms-password>

NOTIFY_DB_USER=notify
NOTIFY_DB_PASSWORD=<strong-notify-password>

JWT_SECRET=<base64-256bit-secret>
JWT_ACCESS_EXPIRATION_MS=3600000
INTERNAL_API_KEY=<strong-internal-api-key>

LMS_PORT=8080
NOTIFICATION_PORT=8081
CORS_ALLOWED_ORIGINS=https://<your-frontend-domain>

# Initial production ADMIN bootstrap (used only if no ADMIN exists yet)
ADMIN_EMAIL=admin@<your-domain>
ADMIN_PASSWORD=<strong-initial-admin-password>
```

> **Oracle Init Script Password Alignment Note:** On a brand-new Oracle volume, `database/init/01-create-users.sql` creates `lms` and `notify` with the development credentials. For production, load `.env` into your shell first and immediately rotate both Oracle user passwords after initial database startup (before starting app containers) so they match `LMS_DB_PASSWORD` and `NOTIFY_DB_PASSWORD` in `.env`:
> ```bash
> set -a; . ./.env; set +a
> docker compose up -d oracle-db
> # Wait until healthy, then rotate passwords inside FREEPDB1:
> docker compose exec -T oracle-db sqlplus -s "sys/${ORACLE_SYS_PASSWORD}@//localhost:1521/FREEPDB1" as sysdba <<EOF
> ALTER USER lms IDENTIFIED BY "${LMS_DB_PASSWORD}";
> ALTER USER notify IDENTIFIED BY "${NOTIFY_DB_PASSWORD}";
> EXIT;
> EOF
> ```

---

## 5. Start the System

```bash
docker compose config --quiet
docker compose up -d --build
```

Monitor startup and health checks:
```bash
docker compose ps
docker compose logs -f lms-service notification-service
```

---

## 6. Verification Checklist

1. **Load `.env` into your shell** before running verification commands that reference environment variables:
   ```bash
   set -a; . ./.env; set +a
   ```
2. **Container Health:** `oracle-db` and `redis` show `healthy`; `lms-service` and `notification-service` show `Up` with `restart: on-failure`.
3. **Database Schemas:**
   ```bash
   docker compose exec -T oracle-db sqlplus -s "lms/${LMS_DB_PASSWORD}@//localhost:1521/FREEPDB1" <<< "SELECT table_name FROM user_tables ORDER BY table_name;"
   docker compose exec -T oracle-db sqlplus -s "notify/${NOTIFY_DB_PASSWORD}@//localhost:1521/FREEPDB1" <<< "SELECT table_name FROM user_tables ORDER BY table_name;"
   ```
4. **Public Swagger UI & OpenAPI:**
   - `curl -fsS http://<SERVER_HOST>:8080/v3/api-docs | head -c 200`
   - Open `http://<SERVER_HOST>:8080/swagger-ui/index.html` and `http://<SERVER_HOST>:8081/swagger-ui/index.html`
5. **Authenticated API Smoke Test:**
   ```bash
   # Verify protected endpoint rejects unauthenticated requests (401):
   curl -i http://<SERVER_HOST>:8080/api/v1/courses

   # Login as bootstrapped ADMIN (requires .env loaded via `set -a; . ./.env; set +a`):
   TOKEN=$(curl -fsS -X POST http://<SERVER_HOST>:8080/api/v1/auth/login \
     -H "Content-Type: application/json" \
     -d "{\"email\":\"${ADMIN_EMAIL}\",\"password\":\"${ADMIN_PASSWORD}\"}" | jq -r '.data.accessToken')

   # Verify authenticated endpoint succeeds (200):
   curl -fsS http://<SERVER_HOST>:8080/api/v1/users/me -H "Authorization: Bearer $TOKEN"
   ```
6. **Post-Bootstrap Cleanup:** After confirming the initial ADMIN can log in, you may clear `ADMIN_PASSWORD=` from `.env` (restarts are already idempotent and skip bootstrap when an ADMIN exists).

---

## 7. Existing Database Migrations (`V2__constraints_and_boolean_migration.sql`)

Never run `docker compose down -v` on a server with existing data. For existing Oracle 23ai/26ai databases initialized with the pre-V2 schema (`is_late NUMBER(1)`, `is_read NUMBER(1)`), apply `database/migrations/V2__constraints_and_boolean_migration.sql` using this runbook.

### 7.1 Required Execution Account & Privileges
- **Account:** `SYS` connected `AS SYSDBA` (or a DBA account with `SET CONTAINER`, `ALTER SESSION`, and `ALTER ANY TABLE` / `DROP ANY INDEX` / `CREATE ANY INDEX` privileges).
- **Why required:** `V2__constraints_and_boolean_migration.sql` runs `ALTER SESSION SET CONTAINER = FREEPDB1`, switches across both `LMS` and `NOTIFY` schemas (`ALTER SESSION SET CURRENT_SCHEMA = lms` and `notify`), adds `CHECK` constraints, swaps `NUMBER(1)` columns for native `BOOLEAN` columns, and drops/recreates `NOTIFY.IDX_NOTIFICATIONS_USER_READ`.

### 7.2 Mandatory Pre-Migration Backup & Immutability Warning
> **WARNING — Implicit DDL Commits & Non-Transactional Migration:** Every Oracle DDL statement in `V2__constraints_and_boolean_migration.sql` (`ALTER TABLE`, `DROP COLUMN`, `RENAME COLUMN`, `DROP INDEX`, `CREATE INDEX`) triggers an **implicit commit**. After copying values into temporary `BOOLEAN` columns, the script drops the old `NUMBER(1)` columns (`submissions.is_late`, `notifications.is_read`). **This migration cannot be undone with a SQL `ROLLBACK`.**

1. **Stop application traffic** (`docker compose stop lms-service notification-service`) before migrating.
2. **Take an Oracle Data Pump backup** of both schemas inside `FREEPDB1` before running any DDL:
   ```bash
   set -a; . ./.env; set +a
   docker compose exec -T oracle-db expdp "sys/${ORACLE_SYS_PASSWORD}@//localhost:1521/FREEPDB1 AS SYSDBA" \
     schemas=LMS,NOTIFY \
     directory=DATA_PUMP_DIR \
     dumpfile=route_lms_pre_v2_%U.dmp \
     logfile=route_lms_pre_v2.log
   ```

### 7.3 Pre-Migration Validation Queries (All Must Return `0`)
Load `.env` and run all five validation queries before executing the migration. **Abort and fix offending rows if any count is greater than `0`.**

```bash
set -a; . ./.env; set +a
docker compose exec -T oracle-db sqlplus -s "sys/${ORACLE_SYS_PASSWORD}@//localhost:1521/FREEPDB1" as sysdba <<'EOF'
ALTER SESSION SET CONTAINER = FREEPDB1;
SELECT COUNT(*) AS invalid_sub_scores       FROM lms.submissions      WHERE score < 0 OR final_score < 0;
SELECT COUNT(*) AS invalid_enrollment_grade FROM lms.enrollments      WHERE final_grade IS NOT NULL AND (final_grade < 0 OR final_grade > 100);
SELECT COUNT(*) AS invalid_cert_grade       FROM lms.certificates     WHERE final_grade < 0 OR final_grade > 100;
SELECT COUNT(*) AS invalid_is_late          FROM lms.submissions      WHERE is_late NOT IN (0, 1) OR is_late IS NULL;
SELECT COUNT(*) AS invalid_is_read          FROM notify.notifications WHERE is_read NOT IN (0, 1) OR is_read IS NULL;
EXIT;
EOF
```

### 7.4 Execute `V2__constraints_and_boolean_migration.sql` Against `FREEPDB1`
Copy the migration script into the Oracle container and execute it with `WHENEVER SQLERROR EXIT SQL.SQLCODE` (the exact execution method verified in `OracleV2MigrationIT` and `OracleNotifyV2MigrationIT`):

```bash
set -a; . ./.env; set +a
docker compose cp database/migrations/V2__constraints_and_boolean_migration.sql oracle-db:/tmp/V2__constraints_and_boolean_migration.sql
docker compose exec -T oracle-db sqlplus -s "sys/${ORACLE_SYS_PASSWORD}@//localhost:1521/FREEPDB1" as sysdba <<'EOF'
WHENEVER SQLERROR EXIT SQL.SQLCODE;
@/tmp/V2__constraints_and_boolean_migration.sql
EXIT;
EOF
```

Then restart `lms-service` and `notification-service` (`docker compose up -d lms-service notification-service`) and confirm both pass `spring.jpa.hibernate.ddl-auto=validate` on startup.

### 7.5 Recovery Path
Because Oracle DDL issues implicit commits and drops the old `NUMBER(1)` columns, recovery relies on the pre-migration Data Pump backup:
1. Stop `lms-service` and `notification-service`.
2. Restore the `LMS` and `NOTIFY` schemas from `route_lms_pre_v2_*.dmp` using `impdp ... TABLE_EXISTS_ACTION=REPLACE` (or restore to a clean PDB), then deploy the previous application image.
3. Alternatively, if only the column type must be reverted without restoring data, execute an inverse temp-column swap (`NUMBER(1)` column → copy `CASE WHEN col THEN 1 ELSE 0 END` → drop `BOOLEAN` column → rename) during a maintenance window.

### 7.6 Applying `V3__cohort_optimistic_locking_version.sql` (Phase 12.2)
Apply migrations in strict version order (`V2` before `V3`) on existing databases that were created prior to Phase 12.2:
- **Required execution account & privileges (sole supported method):** `SYS AS SYSDBA` connected to PDB `FREEPDB1`. Because `V3__cohort_optimistic_locking_version.sql` executes `ALTER SESSION SET CONTAINER = FREEPDB1` and `ALTER SESSION SET CURRENT_SCHEMA = lms` before altering `LMS.COHORTS`, it requires `SYSDBA` (`SET CONTAINER`, `ALTER SESSION`, and `ALTER ANY TABLE` on `LMS`). Do **not** run this script as the `lms` schema owner.
- **Target objects:** Connection container `FREEPDB1`, schema owner `LMS`, column `LMS.COHORTS.VERSION NUMBER(19) DEFAULT 0 NOT NULL` (preserves all existing cohort rows with default `0`; never modifies `NOTIFY`).
- **Backup & DDL warning:** Take an `expdp` Data Pump backup of `LMS` before running. Oracle `ALTER TABLE` triggers an **implicit commit** and cannot be undone with SQL `ROLLBACK`.
- **Precondition check (must return `0` before running V3):**
  ```bash
  set -a; . ./.env; set +a
  docker compose exec -T oracle-db sqlplus -s "sys/${ORACLE_SYS_PASSWORD}@//localhost:1521/FREEPDB1" as sysdba <<< \
    "SELECT COUNT(*) FROM dba_tab_columns WHERE owner = 'LMS' AND table_name = 'COHORTS' AND column_name = 'VERSION';"
  ```
- **Execute V3 (verified in `OracleV3MigrationIT` against real Oracle 23ai Free):**
  ```bash
  set -a; . ./.env; set +a
  docker compose cp database/migrations/V3__cohort_optimistic_locking_version.sql oracle-db:/tmp/V3__cohort_optimistic_locking_version.sql
  docker compose exec -T oracle-db sqlplus -s "sys/${ORACLE_SYS_PASSWORD}@//localhost:1521/FREEPDB1" as sysdba <<'EOF'
  WHENEVER SQLERROR EXIT SQL.SQLCODE;
  @/tmp/V3__cohort_optimistic_locking_version.sql
  EXIT;
  EOF
  ```
- **Verify:** Restart `lms-service` (`docker compose up -d lms-service`) and confirm `spring.jpa.hibernate.ddl-auto=validate` succeeds. All existing cohorts receive initial `version = 0` without modifying `NOTIFY`.
