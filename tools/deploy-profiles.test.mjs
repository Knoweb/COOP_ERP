// Automated verification of production deployment profile artifacts and rules
// (PRD-01 to PRD-07 and PRD-12 to PRD-18; Step B1 & B5).
// Run with: node tools/deploy-profiles.test.mjs

import { readFileSync, existsSync } from "node:fs";
import { resolve, dirname } from "node:path";
import { fileURLToPath } from "node:url";
import assert from "node:assert/strict";
import { test } from "node:test";

const __dirname = dirname(fileURLToPath(import.meta.url));
const ROOT = resolve(__dirname, "..");
const DEPLOY_DIR = resolve(ROOT, "infra/deploy");

test("PRD-07 & Step B5: resources-prod.yml memory limits for 4 vCPU / 16 GB server", () => {
  const content = readFileSync(resolve(DEPLOY_DIR, "resources-prod.yml"), "utf8");
  assert.match(content, /postgres:\s*\n\s*mem_limit:\s*4096m/);
  assert.match(content, /backend:\s*\n\s*mem_limit:\s*6144m/);
  assert.match(content, /keycloak:\s*\n\s*mem_limit:\s*2048m/);
  assert.match(content, /rabbitmq:\s*\n\s*mem_limit:\s*1024m/);
  assert.match(content, /minio:\s*\n\s*mem_limit:\s*1024m/);
  assert.match(content, /pgbouncer:\s*\n\s*mem_limit:\s*64m/);
  assert.match(content, /caddy:\s*\n\s*mem_limit:\s*256m/);
});

test("PRD-12: MinIO image digest pinning and parameterization in compose.yml", () => {
  const content = readFileSync(resolve(DEPLOY_DIR, "compose.yml"), "utf8");
  // minio/minio pinned with sha256 digest
  assert.match(content, /image:\s*minio\/minio:RELEASE\.[0-9T\-:Z]+@sha256:[a-f0-9]{64}/);
  // minio/mc pinned with sha256 digest
  assert.match(content, /image:\s*minio\/mc:RELEASE\.[0-9T\-:Z]+@sha256:[a-f0-9]{64}/);
  // mailpit scoped to demo profile
  assert.match(content, /profiles:\s*\["demo"\]/);
  // parameterization of hosts
  assert.match(content, /\$\{POSTGRES_HOST:-postgres\}/);
  assert.match(content, /\$\{KEYCLOAK_HOST:-keycloak\}/);
  assert.match(content, /\$\{MINIO_HOST:-minio\}/);
  assert.match(content, /\$\{RABBITMQ_HOST:-rabbitmq\}/);
  assert.match(content, /\$\{PGBOUNCER_HOST:-pgbouncer\}/);
});

test("PRD-14, PRD-16, PRD-17: compose.prod.yml read_only, tmpfs, and production env guards", () => {
  const content = readFileSync(resolve(DEPLOY_DIR, "compose.prod.yml"), "utf8");
  const readOnlyMatches = content.match(/read_only:\s*true/g);
  // All 7 services have read_only: true
  assert.equal(readOnlyMatches?.length, 7, "All 7 services must specify read_only: true");

  const tmpfsMatches = content.match(/tmpfs:/g);
  assert.equal(tmpfsMatches?.length, 7, "All 7 services must specify tmpfs mounts");

  assert.match(content, /COOP_ERP_PRODUCTION:\s*"true"/);
  assert.match(content, /COOP_ERP_PROFILE:\s*"prod"/);
  assert.match(content, /COOP_ERP_HELLO_ENABLED:\s*"false"/);
  assert.match(content, /COOP_ERP_DEMO_LOAD:\s*"false"/);
  assert.match(content, /COOP_ERP_MFA_PASSWORD_REAUTH_COUNTS:\s*"false"/);
  assert.match(content, /MIGRATION_OUT_OF_ORDER:\s*"false"/);
  assert.match(content, /Asia\/Colombo/);
});

test("PRD-01, PRD-06, PRD-18: Caddyfile.prod front-door hardening", () => {
  const content = readFileSync(resolve(DEPLOY_DIR, "Caddyfile.prod"), "utf8");
  assert.match(content, /Strict-Transport-Security "max-age=31536000; includeSubDomains; preload"/);
  assert.match(content, /"profile":\s*"prod"/);
  assert.match(content, /"hideHello":\s*true/);
  // Must NOT have a route / handle for /mail or reverse proxy to mailpit
  assert.doesNotMatch(content, /handle\s+\/mail/);
  assert.doesNotMatch(content, /reverse_proxy.*mailpit/);
});

test("PRD-02, PRD-03: realm-prod.json security policy and zero demo users", () => {
  const json = JSON.parse(readFileSync(resolve(DEPLOY_DIR, "realm-prod.json"), "utf8"));
  assert.equal(json.realm, "coop");
  assert.equal(json.bruteForceProtected, true);
  assert.match(json.passwordPolicy, /length\(12\)/);
  assert.match(json.passwordPolicy, /passwordBlacklist/);
  assert.equal(json.sslRequired, "external");

  // Web client direct access grant must be false
  const webClient = json.clients.find((c) => c.clientId === "coop-erp-web");
  assert(webClient, "coop-erp-web client must be defined");
  assert.equal(webClient.directAccessGrantsEnabled, false);

  // NO demo users permitted
  assert.equal(json.users.length, 1);
  assert.equal(json.users[0].username, "service-account-coop-erp-backend");
});

test("PRD-05, PRD-18: postgres/bootstrap-prod.sql minimal bootstrap", () => {
  const sql = readFileSync(resolve(DEPLOY_DIR, "postgres/bootstrap-prod.sql"), "utf8");
  // Federation entity
  assert.match(sql, /'0190f000-0000-7000-8000-000000000001'/);
  assert.match(sql, /'FEDERATION'/);
  // Initial fed-admin
  assert.match(sql, /'0190f000-0000-7000-8000-0000000000a1'/);
  assert.match(sql, /'fed-admin'/);
  // Hello module excluded
  assert.match(sql, /WHERE module != 'hello'/);
});

test("PRD-01, PRD-05: lib.sh production domain validation and sync", () => {
  const lib = readFileSync(resolve(DEPLOY_DIR, "lib.sh"), "utf8");
  assert.match(lib, /validate_production_domain/);
  assert.match(lib, /compose\.prod\.yml/);
  assert.match(lib, /resources-prod\.yml/);
  assert.match(lib, /Caddyfile\.prod/);
  assert.match(lib, /bootstrap-prod\.sql/);
  assert.match(lib, /realm-prod\.json/);
});

test("PRD-05: demo-data.sh strictly refuses production profile", () => {
  const script = readFileSync(resolve(DEPLOY_DIR, "demo-data.sh"), "utf8");
  assert.match(script, /demo-data\.sh is refused in production profile/);
});

test("PRD-01, PRD-03, PRD-05: bootstrap.sh profile flag and production paths", () => {
  const script = readFileSync(resolve(DEPLOY_DIR, "bootstrap.sh"), "utf8");
  assert.match(script, /--profile/);
  assert.match(script, /validate_production_domain/);
  assert.match(script, /COOP_ERP_PROFILE=prod/);
  assert.match(script, /COOP_ERP_PRODUCTION=true/);
  assert.match(script, /COOP_ERP_HELLO_ENABLED=false/);
  assert.match(script, /COOP_ERP_MFA_PASSWORD_REAUTH_COUNTS=false/);
  assert.match(script, /bootstrap-prod\.sql/);
  assert.match(script, /UPDATE_PASSWORD/);
});
