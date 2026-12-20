# SimplePoint Backup & Disaster Recovery Runbook

This runbook defines production backup policies, restore procedures, and post-recovery verification gates for SimplePoint deployments in both **microservices** and **standalone** modes.

---

## 1. Recovery Objectives & Component Inventory

| Component | Authoritative Data | Backup Mechanism | Suggested Frequency | Target RPO |
| --- | --- | --- | --- | --- |
| **PostgreSQL 17** (`pgvector`, `pg_trgm`) | All business records, RBAC/tenants, Flowable workflows, `db-scheduler`, AI vectors, transactional outbox/inbox | Base backup + continuous WAL archiving (PITR) + nightly `pg_dump -Fc` | WAL: continuous (`<= 5 min`); Base/Logical: daily | <= 5 min |
| **MinIO / S3** | Attachments, form files, mobile releases, AI knowledge documents | Bucket versioning + cross-region/site replication (`mc replicate` / `mc mirror`) | Continuous async replication + daily diff check | <= 15 min |
| **Redis 7+** | HTTP/OAuth2 sessions, authorization version cache, rate-limit counters, MCP session affinity | AOF (`appendonly yes`, `appendfsync everysec`) + RDB snapshots | Hourly RDB (ephemeral-tolerant; safe cold rebuild) | Best-effort (rebuildable) |
| **RabbitMQ 3.13 / 4.x** | Cross-service durable event exchanges, queues, DLQs, policies, users | Definitions JSON export + declarative installer `broker` command | On topology change + daily export | Zero message loss via DB Outbox |
| **Consul** (microservices only) | KV configuration (`simplepoint/config/**`), ACLs | `consul snapshot save` | Hourly + before config changes | <= 1 hour |
| **Keyring & Encryption Secrets** | `PS256` OAuth2 signing keyring, storage/OAuth2/AI AES encryption keys, API key pepper | Encrypted KMS / Vault / HSM off-site backup | On every rotation | 0 (mandatory before restore) |

> **Critical Prerequisite:** PostgreSQL stores encrypted provider credentials (`storage`, `oauth2`, `ai`). Restoring the database without matching encryption keys (`SIMPLEPOINT_STORAGE_CREDENTIAL_ENCRYPTION_KEY`, `SIMPLEPOINT_OAUTH2_EXTERNAL_PROVIDER_CREDENTIAL_ENCRYPTION_KEY`, `SIMPLEPOINT_AI_CREDENTIAL_ENCRYPTION_KEY`, `SIMPLEPOINT_AI_API_KEY_HASH_PEPPER`) and the `PS256` signing keyring renders stored secrets unreadable. Back up key material in a separate KMS/Vault domain before enabling production traffic.

---

## 2. PostgreSQL Logical & PITR WAL Backup / Restore

### 2.1 Logical Backup (`pg_dump`)

Run nightly logical dumps as a portable fallback alongside physical PITR backups:

```bash
BACKUP_DATE="$(date -u +%Y%m%dT%H%M%SZ)"
BACKUP_DIR="/var/backups/simplepoint/postgres/${BACKUP_DATE}"
install -d -m 0700 "${BACKUP_DIR}"

# 1. Roles and tablespaces
pg_dumpall --globals-only \
  --host="${PGHOST}" --port="${PGPORT:-5432}" --username="${PGUSER}" \
  > "${BACKUP_DIR}/globals.sql"

# 2. Custom-format compressed database dump (includes schema, data, extensions metadata)
pg_dump --format=custom --compress=6 --no-owner --no-privileges \
  --host="${PGHOST}" --port="${PGPORT:-5432}" --username="${PGUSER}" \
  --dbname="${PGDATABASE:-simplepoint}" \
  --file="${BACKUP_DIR}/simplepoint.dump"

# 3. Verify archive readability and generate SHA-256 manifest
pg_restore --list "${BACKUP_DIR}/simplepoint.dump" > "${BACKUP_DIR}/toc.txt"
sha256sum "${BACKUP_DIR}/globals.sql" "${BACKUP_DIR}/simplepoint.dump" > "${BACKUP_DIR}/SHA256SUMS"
```

### 2.2 Continuous WAL Archiving & Physical Base Backup (PITR)

Configure `postgresql.conf` on the primary node (prefer `pgBackRest` or WAL-G in production):

```ini
wal_level = replica
archive_mode = on
archive_timeout = 300
max_wal_senders = 10
wal_keep_size = 2GB
# Example with pgBackRest:
archive_command = 'pgbackrest --stanza=simplepoint archive-push %p'
```

Schedule full and incremental physical backups:

```bash
# Weekly full backup + daily differential backup
pgbackrest --stanza=simplepoint --type=full backup
pgbackrest --stanza=simplepoint --type=diff backup
pgbackrest --stanza=simplepoint info
```

### 2.3 Point-in-Time Recovery (PITR) Procedure

1. **Stop all SimplePoint application workloads** (scale deployments to `0` or stop `standalone`) to prevent split-brain writes during restore.
2. **Verify target PostgreSQL binary includes `pgvector` and `pg_trgm` extensions** (matching PostgreSQL 17 baseline).
3. **Restore to target timestamp** (UTC ISO-8601):

   ```bash
   systemctl stop postgresql
   rm -rf /var/lib/postgresql/17/main/*

   pgbackrest --stanza=simplepoint \
     --type=time \
     --target="2026-12-20 04:55:00+00" \
     --target-action=promote \
     restore

   systemctl start postgresql
   ```

   For logical restore into a clean database instead of PITR:

   ```bash
   psql -U postgres -c "CREATE DATABASE simplepoint;"
   psql -U postgres -d simplepoint -c "CREATE EXTENSION IF NOT EXISTS vector; CREATE EXTENSION IF NOT EXISTS pg_trgm;"
   pg_restore --no-owner --no-privileges --exit-on-error --jobs=4 \
     -U postgres -d simplepoint "${BACKUP_DIR}/simplepoint.dump"
   ```

4. **Verify schema integrity and zero drift** using the offline installer (`chmod 600 /private/installation.properties`):

   ```bash
   simplepoint-platform-installation-host verify /private/installation.properties
   ```

5. **Inspect transactional outbox / inbox state** before restarting services:

   ```sql
   SELECT direction, state, COUNT(*)
   FROM sp_platform_event_jobs
   GROUP BY direction, state
   ORDER BY direction, state;
   ```

   If `PROCESSING` rows were orphaned mid-crash, their leases expire automatically once workers resume; investigate any `DEAD` rows before audited replay.

---

## 3. MinIO / S3 Object Storage Replication & Restore

### 3.1 Continuous Replication (Primary -> DR Bucket)

Enable bucket versioning on both source and destination buckets and configure active replication:

```bash
mc alias set primary https://minio-primary.internal "${PRIMARY_ACCESS_KEY}" "${PRIMARY_SECRET_KEY}"
mc alias set dr      https://minio-dr.internal      "${DR_ACCESS_KEY}"      "${DR_SECRET_KEY}"

mc version enable primary/simplepoint
mc version enable dr/simplepoint

# Configure bucket replication (or scheduled mirror for air-gapped DR)
mc replicate add primary/simplepoint \
  --remote-bucket "https://${DR_REPL_USER}:${DR_REPL_PASS}@minio-dr.internal/simplepoint" \
  --replicate "delete,delete-marker,existing-objects" \
  --priority 1
```

### 3.2 Daily Integrity Check & Restore

```bash
# Audit drift between primary and DR object stores
mc diff primary/simplepoint dr/simplepoint

# Restore objects from DR into a freshly provisioned bucket
mc mb --ignore-existing new-primary/simplepoint
mc mirror --preserve --overwrite dr/simplepoint new-primary/simplepoint
```

After restoring objects, verify `SIMPLEPOINT_STORAGE_BOOTSTRAP_MINIO_ENDPOINT` / stored provider endpoint records in `common` point to the active bucket endpoint.

---

## 4. Redis Persistence & Recovery

### 4.1 Backup Configuration

Enable both AOF and periodic RDB snapshots in `redis.conf`:

```ini
appendonly yes
appendfsync everysec
save 900 1
save 300 10
save 60 10000
```

Back up `dump.rdb` (after `redis-cli BGSAVE`) and `appendonlydir/` to encrypted off-host storage:

```bash
redis-cli -h "${REDIS_HOST}" -p "${REDIS_PORT:-6379}" -a "${REDIS_PASSWORD}" --no-auth-warning BGSAVE
# Wait until LASTSAVE advances, then copy /data/dump.rdb and /data/appendonlydir/
```

### 4.2 Recovery Behavior

- **Warm restore:** Stop Redis, place `dump.rdb` (and/or `appendonlydir/`) into `/data` owned by the `redis` user, and start Redis.
- **Cold DR rebuild (safe):** Because Redis does not hold primary system-of-record business data (only sessions, authorization-version caches, rate-limit buckets, and MCP session affinity), starting a clean Redis instance is safe during catastrophic failover. Active users will simply re-authenticate and authorization caches will repopulate from PostgreSQL.

---

## 5. RabbitMQ Definitions Export & Topology Recovery

### 5.1 Export Definitions & Policies

```bash
BACKUP_DATE="$(date -u +%Y%m%dT%H%M%SZ)"
curl -fsS -u "${RABBITMQ_ADMIN_USER}:${RABBITMQ_ADMIN_PASS}" \
  "http://${RABBITMQ_HOST}:15672/api/definitions" \
  -o "/var/backups/simplepoint/rabbitmq/definitions-${BACKUP_DATE}.json"
chmod 0600 "/var/backups/simplepoint/rabbitmq/definitions-${BACKUP_DATE}.json"
```

### 5.2 Restore Topology

SimplePoint prefers declarative, idempotent topology provisioning via the offline installer (avoiding drift):

```bash
# 1. Review and apply exchanges, queues, DLQs, and per-module broker ACLs
simplepoint-platform-installation-host broker-review /private/installation.properties
simplepoint-platform-installation-host broker        /private/installation.properties
```

Alternatively, import a saved definitions file into a fresh cluster:

```bash
curl -fsS -u "${RABBITMQ_ADMIN_USER}:${RABBITMQ_ADMIN_PASS}" \
  -H "Content-Type: application/json" \
  -X POST --data-binary "@/var/backups/simplepoint/rabbitmq/definitions-${BACKUP_DATE}.json" \
  "http://${RABBITMQ_HOST}:15672/api/definitions"
```

> **Durability Guarantee:** SimplePoint publishes cross-service events through the PostgreSQL transactional outbox (`simplepoint-events-jdbc`). After restoring RabbitMQ topology, any unacknowledged/pending outbox events in PostgreSQL will be delivered automatically when services start (at-least-once semantics with consumer inbox deduplication).

---

## 6. Consul KV Snapshot Backup & Restore (Microservices Mode)

Standalone deployments do not use Consul and may skip this section.

### 6.1 Snapshot Backup

```bash
BACKUP_DATE="$(date -u +%Y%m%dT%H%M%SZ)"
SNAP_FILE="/var/backups/simplepoint/consul/consul-${BACKUP_DATE}.snap"

CONSUL_HTTP_ADDR="${CONSUL_HTTP_ADDR}" CONSUL_HTTP_TOKEN="${CONSUL_HTTP_TOKEN}" \
  consul snapshot save "${SNAP_FILE}"
consul snapshot inspect "${SNAP_FILE}"
```

### 6.2 Snapshot Restore

```bash
CONSUL_HTTP_ADDR="${CONSUL_HTTP_ADDR}" CONSUL_HTTP_TOKEN="${CONSUL_HTTP_TOKEN}" \
  consul snapshot restore "${SNAP_FILE}"

# Verify platform configuration root and bootstrap marker
curl -fsS -H "X-Consul-Token: ${CONSUL_HTTP_TOKEN}" \
  "${CONSUL_HTTP_ADDR}/v1/kv/simplepoint/bootstrap/status?raw"
```

If rebuilding Consul without a snapshot, re-run the `open-simplepoint-bootstrap` configuration job with the target production profile before starting microservices.

---

## 7. Ordered Disaster Recovery Sequence

Execute recovery strictly in dependency order:

1. **Secrets & Keyring:** Restore Kubernetes Secrets / Vault entries (DB credentials, Redis/RabbitMQ/MinIO credentials, encryption keys, `PS256` signing keyring).
2. **PostgreSQL:** Restore via PITR or logical dump, verify `pgvector` and `pg_trgm`, then run `simplepoint-platform-installation-host verify`.
3. **MinIO / S3:** Cut over or mirror bucket data and verify object count/integrity.
4. **Redis:** Restore snapshot or initialize clean instance with AOF enabled.
5. **RabbitMQ:** Provision broker topology via `simplepoint-platform-installation-host broker` (or definitions import) and confirm `rabbitmq_prometheus` (`:15692`) is active.
6. **Consul (microservices only):** Restore Consul Raft snapshot and verify `simplepoint/config/**` KV keys.
7. **Application Workloads:**
   - **Standalone mode:** Scale `simplepoint-standalone` back to target replicas (`helm upgrade --install ... --set deploymentMode=standalone`).
   - **Microservices mode:** Bring up `authorization` -> `common` -> `auditing`, `dna`, `app`, `workflow`, `scheduler`, `mcp-gateway`, `ai` -> `host`.

---

## 8. Post-Recovery Verification Checklist

Do not declare recovery complete until every gate below passes:

- [ ] **Schema & Migration Integrity:** `simplepoint-platform-installation-host verify /private/installation.properties` exits `0` with zero checksum drift.
- [ ] **Backend Readiness:** `/actuator/health` and `/actuator/health/readiness` return HTTP `200` with status `UP` on every service.
- [ ] **Event Bus & Outbox Health:** `moduleEventTransportHealthIndicator` and `moduleEventStorageHealthIndicator` report `UP`; Prometheus metric `simplepoint_events_jobs{state="DEAD"}` is `0` and RabbitMQ DLQs are empty.
- [ ] **Frontend Micro-Frontend Delivery:** Root UI HTML (`/`), every module's `mf-manifest.json`, and its declared JS/CSS bundles return HTTP `200` (backend health alone never proves UI availability).
- [ ] **Authentication & OAuth2 JWKS:** Login flow issues valid `PS256` JWTs matching `/oauth2/jwks`, and cross-service `ServiceRouter` calls succeed without `401/403`.
- [ ] **Object Storage Smoke Test:** Uploading and downloading a test attachment succeeds against the restored MinIO/S3 endpoint.
- [ ] **Scheduler & Workflow Recovery:** `scheduler` resumes polling `db-scheduler` jobs and `workflow` lists existing Flowable process definitions/tasks without errors.
- [ ] **Observability Active:** Prometheus scrapes `/actuator/prometheus` cleanly across all pods (`ServiceDown` clear), Grafana dashboard populates live data, and OTel Collector receives traces (if opt-in tracing is enabled).
- [ ] **DR Drill Record:** Log actual RPO/RTO timings, restoration anomalies, and follow-up remediation actions after every quarterly DR game day.
