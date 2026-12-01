# Point-in-Time Recovery (PITR) Runbook (PRD-09)

Production PostgreSQL continuously ships Write-Ahead Log (WAL) segments to the Backup & Watch server using `pgBackRest` (`archive_timeout = 300` seconds, giving an RPO < 15 minutes).

## Configuration Files
- `pgbackrest/pgbackrest.conf`: `coop-erp` stanza, SFTP repository on `PGBACKREST_REPO_HOST`, AES-256-CBC encrypted, 14-day full retention.
- `postgres/postgresql.prod.conf`: `wal_level = replica`, `archive_mode = on`, `archive_command = 'pgbackrest --stanza=coop-erp archive-push %p'`, `archive_timeout = 300`.

## Restore to a Specific Timestamp
1. Identify the target UTC timestamp before the incident (e.g. `2026-12-01T02:15:00Z`).
2. Run:
   ```bash
   sudo /opt/coop-erp/pitr-restore.sh "2026-12-01T02:15:00Z"
   ```
3. The script stops `backend`, `keycloak`, `pgbouncer`, and `postgres`, restores the cluster to the exact timestamp with `--target-action=promote`, restarts the stack, and runs `smoke`.
