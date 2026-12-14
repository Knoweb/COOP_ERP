#!/usr/bin/env bash
# Point-in-Time Recovery (PITR) restore-to-timestamp script (PRD-09).
# Usage: sudo /opt/coop-erp/pitr-restore.sh <ISO-8601-timestamp>
# Example: sudo /opt/coop-erp/pitr-restore.sh "2026-12-01T02:15:00Z"
set -euo pipefail

# shellcheck source=lib.sh
. "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/lib.sh"

TARGET_TIME="${1:-}"
[ -n "$TARGET_TIME" ] || fail "usage: pitr-restore.sh <ISO-8601-timestamp> (e.g. 2026-12-01T02:15:00Z)"
[ -f "$APP_DIR/.env" ] || fail "$APP_DIR/.env is missing"

echo "This will stop backend, keycloak, pgbouncer, and postgres, and restore the database"
echo "cluster to $TARGET_TIME using pgBackRest. All changes after $TARGET_TIME will be lost."
printf 'Type pitr-restore to continue: '
read -r answer
[ "$answer" = "pitr-restore" ] || fail "nothing was changed"

say "Stopping application services and PostgreSQL"
compose stop backend keycloak pgbouncer postgres

say "Running pgBackRest PITR restore to $TARGET_TIME"
compose run --rm --no-deps --entrypoint pgbackrest postgres \
  --stanza=coop-erp --type=time --target="$TARGET_TIME" --target-action=promote --delta restore

say "Starting PostgreSQL and application stack"
start_stack

say "Checking health through Caddy"
smoke
echo "PITR restore to $TARGET_TIME completed."
