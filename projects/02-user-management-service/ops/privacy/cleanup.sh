#!/usr/bin/env bash
set -euo pipefail

# profile_anonymization_backup retention housekeeping
# Deletes expired backup rows based on expires_at timestamp. Intended to run as a
# Kubernetes CronJob or invoked manually from an operations shell.

usage() {
  cat <<'EOF'
Usage: cleanup.sh

Environment variables (required unless DATABASE_URL is provided):
  USER_MANAGEMENT_DB_HOST    PostgreSQL host
  USER_MANAGEMENT_DB_PORT    PostgreSQL port (default: 5432)
  USER_MANAGEMENT_DB_NAME    Database name (default: user_management)
  USER_MANAGEMENT_DB_USER    Username
  USER_MANAGEMENT_DB_PASSWORD Password

Optional:
  DATABASE_URL               Full libpq style connection string. If set, host/port/user/password variables are ignored.

The script removes rows from profile_anonymization_backup where expires_at < now()
and prints the number of deleted rows to stdout. When run as a CronJob, ensure
PGPASSWORD (or DATABASE_URL) is scoped with least privilege and masked in logs.
EOF
}

if [[ $# -gt 0 ]]; then
  case "$1" in
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "Unknown argument: $1" >&2
      usage >&2
      exit 1
      ;;
  esac
fi

SQL="DELETE FROM profile_anonymization_backup WHERE expires_at < (NOW() AT TIME ZONE 'UTC');"

if [[ -n "${DATABASE_URL:-}" ]]; then
  psql "$DATABASE_URL" --command="$SQL" --set=ON_ERROR_STOP=1 --tuples-only
  exit 0
fi

: "${USER_MANAGEMENT_DB_HOST:?USER_MANAGEMENT_DB_HOST is required when DATABASE_URL is unset}"
: "${USER_MANAGEMENT_DB_USER:?USER_MANAGEMENT_DB_USER is required when DATABASE_URL is unset}"
: "${USER_MANAGEMENT_DB_PASSWORD:?USER_MANAGEMENT_DB_PASSWORD is required when DATABASE_URL is unset}"

DB_PORT="${USER_MANAGEMENT_DB_PORT:-5432}"
DB_NAME="${USER_MANAGEMENT_DB_NAME:-user_management}"

PGPASSWORD="$USER_MANAGEMENT_DB_PASSWORD" psql \
  --host="$USER_MANAGEMENT_DB_HOST" \
  --port="$DB_PORT" \
  --username="$USER_MANAGEMENT_DB_USER" \
  --dbname="$DB_NAME" \
  --command="$SQL" \
  --set=ON_ERROR_STOP=1 \
  --tuples-only
