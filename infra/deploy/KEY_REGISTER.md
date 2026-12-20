# Key & Secret Register (PRD-11)

This register documents every secret and cryptographic key in `/opt/coop-erp/.env` and its off-server sealed copy. **Never commit real secrets to git.**

## 1. Secret Inventory

| Variable | Purpose | Owner | Rotation |
|---|---|---|---|
| `POSTGRES_PASSWORD` | PostgreSQL superuser (`postgres`) password | Platform / DBA | Annual or on staff change |
| `APP_DB_PASSWORD` | Application DB role (`coop_app`) password | Platform / DBA | Annual |
| `MIGRATION_DB_PASSWORD` | Flyway migrator role (`coop_migrator`) password | Platform / DBA | Annual |
| `RELAY_DB_PASSWORD` | Outbox relay role (`coop_relay`) password | Platform / DBA | Annual |
| `KEYCLOAK_ADMIN_PASSWORD` | Keycloak bootstrap admin password | Security Officer | Quarterly / on staff change |
| `KEYCLOAK_DB_PASSWORD` | Keycloak DB role (`keycloak`) password | Platform / DBA | Annual |
| `RABBITMQ_PASSWORD` | RabbitMQ broker password | Platform | Annual |
| `MINIO_ROOT_PASSWORD` | MinIO object store root password | Platform | Annual |
| `SYNC_SIGNING_PRIVATE_KEY` | Ed25519 private key signing till snapshots & revocations | Security Officer | Planned key ceremony |
| `COOP_ERP_CUSTOMERS_NIC_PEPPER` | HMAC pepper for customer NIC hashing | Security Officer | Never (re-hashing required) |
| `COOP_ERP_IDEMPOTENCY_SECRET` | HMAC secret for idempotency key hashing | Platform | Annual |
| `COOP_ERP_NOTIFICATION_KEY` | Sealing key for pending notification payloads | Platform | Annual |
| `COOP_ERP_NOTIFICATION_RECIPIENT_HASH_KEY` | HMAC key for notification recipient hashes | Security Officer | Annual |
| `BACKUP_AGE_RECIPIENT` | Public `age` key used by `backup.sh` on the app server | Backup Operator | Annual |
| `BACKUP_AGE_IDENTITY` | Private `age` key (**kept off-server**) used by `restore.sh` | Security Officer | Annual |
| `BACKUP_S3_ACCESS_KEY` / `BACKUP_S3_SECRET_KEY` | Credentials for off-site backup bucket | Backup Operator | Semi-annual |
| `AUDIT_ANCHORS_S3_BUCKET` | Object-locked off-site bucket for `audit-anchors` | Security Officer | N/A (bucket name) |
| `SMTP_USERNAME` / `SMTP_PASSWORD` | External mail relay credentials | Platform | Semi-annual |

## 2. Sealed-Copy Procedure

1. After `bootstrap.sh` or any key rotation, encrypt `/opt/coop-erp/.env` using `age` with the Security Officer's public key:
   ```bash
   age -r "<SECURITY_OFFICER_AGE_PUBLIC_KEY>" -o env-sealed-$(date -u +%Y%m%d).age /opt/coop-erp/.env
   ```
2. Store the encrypted `.age` file in at least two off-server locations (e.g., Federation hardware vault + Backup & Watch server).
3. Keep `BACKUP_AGE_IDENTITY` (the private decryption key) **off the application server** at all times; only bring it onto the server during an active `restore.sh` operation and shred it afterwards.
