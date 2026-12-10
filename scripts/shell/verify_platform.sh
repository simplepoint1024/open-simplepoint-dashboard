#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
WITH_DIST=false
WITH_BROWSER=false
WITH_ALL_BROWSER=false
WITH_POSTGRES=false
POSTGRES_IMAGE="${SP_VERIFY_POSTGRES_IMAGE:-simplepoint/postgres-pgvector:composition-test}"
POSTGRES_PORT="${SP_VERIFY_POSTGRES_PORT:-25432}"

usage() {
  cat <<'EOF'
Usage: scripts/shell/verify_platform.sh [options]

Runs the local platform verification gates matching .github/workflows/ci.yml.

Options:
  --with-dist         Also build simplepoint-service-standalone:installDist (verifies frontend federation assets)
  --with-browser      Include core headless Chrome smoke suites (smoke-mf + App Workbench + App Execution)
  --with-all-browser  Include the full headless Chrome smoke matrix in verify-frontend.mjs
  --with-postgres     Run real PostgreSQL migration & tenant adoption tests (starts isolated Docker Postgres if SP_MIGRATIONS_POSTGRES_URL is unset)
  -h, --help          Show this help message
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --with-dist) WITH_DIST=true ;;
    --with-browser) WITH_BROWSER=true ;;
    --with-all-browser) WITH_ALL_BROWSER=true ;;
    --with-postgres) WITH_POSTGRES=true ;;
    -h|--help) usage; exit 0 ;;
    *) echo "Unknown option: $1" >&2; usage; exit 1 ;;
  esac
  shift
done

resolve_java_home() {
  if [[ -n "${JAVA_HOME:-}" && -x "${JAVA_HOME}/bin/java" ]]; then
    if "${JAVA_HOME}/bin/java" -version 2>&1 | grep -q 'version "21\.'; then
      return 0
    fi
  fi
  for candidate in \
    "${HOME}/.jdks"/ms-21* \
    "${HOME}/.jdks"/*21* \
    /usr/lib/jvm/java-21-* \
    /usr/lib/jvm/temurin-21*; do
    if [[ -x "${candidate}/bin/java" ]]; then
      export JAVA_HOME="${candidate}"
      return 0
    fi
  done
  echo "JDK 21 is required for Gradle build verification. Set JAVA_HOME to a JDK 21 installation." >&2
  exit 1
}

resolve_java_home
echo "[verify] Using JAVA_HOME=${JAVA_HOME}"

cd "${ROOT_DIR}"

echo "[verify] 1/4 Backend module boundaries, Google Checkstyle and unit tests"
./gradlew verifyModuleBoundaries checkstyleMain checkstyleTest test -Psimplepoint.frontend.skip=true --console=plain

echo "[verify] 2/4 Frontend quality gates"
if [[ "${WITH_ALL_BROWSER}" == "true" ]]; then
  (cd "${ROOT_DIR}/simplepoint-react" && node scripts/verify-frontend.mjs)
elif [[ "${WITH_BROWSER}" == "true" ]]; then
  (cd "${ROOT_DIR}/simplepoint-react" && node scripts/verify-frontend.mjs --core-browser)
else
  (cd "${ROOT_DIR}/simplepoint-react" && node scripts/verify-frontend.mjs --no-browser)
fi

if [[ "${WITH_DIST}" == "true" ]]; then
  echo "[verify] 3/4 Standalone distribution & frontend federation asset verification"
  ./gradlew :simplepoint-services:simplepoint-service-standalone:installDist --console=plain
else
  echo "[verify] 3/4 Skipping standalone distribution (pass --with-dist to enable)"
fi

if [[ "${WITH_POSTGRES}" == "true" ]]; then
  echo "[verify] 4/4 Real PostgreSQL migration & tenant adoption verification"
  STARTED_CONTAINER=""
  cleanup_pg() {
    if [[ -n "${STARTED_CONTAINER}" ]]; then
      docker rm -f "${STARTED_CONTAINER}" >/dev/null 2>&1 || true
    fi
  }
  trap cleanup_pg EXIT

  if [[ -z "${SP_MIGRATIONS_POSTGRES_URL:-}" ]]; then
    STARTED_CONTAINER="sp-verify-pg-$$"
    if ! docker image inspect "${POSTGRES_IMAGE}" >/dev/null 2>&1; then
      POSTGRES_IMAGE="pgvector/pgvector:pg17"
    fi
    docker run -d --name "${STARTED_CONTAINER}" \
      -p "127.0.0.1:${POSTGRES_PORT}:5432" \
      -e POSTGRES_USER=sp_test \
      -e POSTGRES_PASSWORD=sp_test_pass \
      -e POSTGRES_DB=migration_test \
      "${POSTGRES_IMAGE}" >/dev/null
    for _ in $(seq 1 30); do
      if docker exec "${STARTED_CONTAINER}" psql -U sp_test -d migration_test -c "SELECT 1;" >/dev/null 2>&1; then
        break
      fi
      sleep 1
    done
    docker exec "${STARTED_CONTAINER}" psql -U sp_test -d migration_test -c "CREATE DATABASE migration_identity_test;" >/dev/null
    docker exec "${STARTED_CONTAINER}" psql -U sp_test -d migration_test -c "CREATE DATABASE migration_installation_test;" >/dev/null
    export SP_MIGRATIONS_POSTGRES_URL="jdbc:postgresql://127.0.0.1:${POSTGRES_PORT}/migration_test"
    export SP_MIGRATIONS_POSTGRES_USER="sp_test"
    export SP_MIGRATIONS_POSTGRES_PASSWORD="sp_test_pass"
    export SP_TENANT_PACKAGE_TEST_POSTGRES_URL="jdbc:postgresql://127.0.0.1:${POSTGRES_PORT}/migration_installation_test"
    export SP_TENANT_PACKAGE_TEST_POSTGRES_USER="sp_test"
    export SP_TENANT_PACKAGE_TEST_POSTGRES_PASSWORD="sp_test_pass"
  fi

  ./gradlew \
    :simplepoint-platform:simplepoint-platform-composition-verification:test \
    :simplepoint-platform:simplepoint-platform-installation-host:test --tests "*TenantAdoptionInstallationPostgresTest" \
    :simplepoint-plugins:simplepoint-plugins-rbac:simplepoint-plugin-rbac-tenant-implementation:test --tests "*BuiltInTenantPreparationPostgresTest" \
    -Psimplepoint.frontend.skip=true --console=plain
else
  echo "[verify] 4/4 Skipping real PostgreSQL tests (pass --with-postgres to enable)"
fi

echo "[verify] All selected platform verification gates passed."
