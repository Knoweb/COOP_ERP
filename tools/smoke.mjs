// Smoke test of the running local stack: `make smoke` after `make up`, or `make smoke TWO=1`
// after `make up-2`. The pipeline runs the second form on every push (17A section 11, e2e).
//
// It checks, from outside and through the published ports, that the pieces work together:
// the backend is healthy and migrated, the web client answers, the dev realm issues tokens
// with the scope claims, the hello module respects scope and idempotency through PgBouncer,
// errors are translated, and with TWO=1 that nginx really alternates between two instances.
//
// What it is not: the browser. Signing in, the scope banner, the hello screen in three
// languages and what each role may do are the Playwright tests in web/e2e (`make e2e`, S0-07
// step 5), which run after this one and replace nothing here: this checks the API and the
// realm from outside, they check what a user sees.
//
// Node standard library only (fetch is built in from Node 18).

const BACKEND = process.env.SMOKE_BACKEND ?? "http://localhost:8080";
const WEB = process.env.SMOKE_WEB ?? "http://localhost:5173";
const KEYCLOAK = process.env.SMOKE_KEYCLOAK ?? "http://localhost:8085";
const TWO_INSTANCES = process.argv.includes("--two");

// The development entities of infra/compose/realm-dev.json and the hello seed.
const FEDERATION = "0190f000-0000-7000-8000-000000000001";
const MPCS = "0190f000-0000-7000-8000-000000000002";
const GREETINGS = `${BACKEND}/v1/hello/greetings`;
// The users of the dev realm (infra/compose/realm-dev.json) and of seed/m1security/users.dev.sql.
// Permissions are enforced in the stack (K-03b), so the user that registers must hold a role
// there, and every request carries that user's token (K-02): the smoke test signs in as the
// back office does, with the password grant the dev realm allows the web client. That grant is
// on in realm-dev.json only, for this test and UsersAgainstTheProviderIntegrationTest: with it,
// and with COOP_ERP_MFA_PASSWORD_REAUTH_COUNTS on compose, a password alone passes a step-up.
// A production realm keeps directAccessGrantsEnabled false on coop-erp-web (code and PKCE only).
import { createHmac } from "node:crypto";

const FED_OFFICER_TOTP_SECRET = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ";

function generateTotp(base32Secret, timeMs = Date.now()) {
  const alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
  const cleaned = base32Secret.toUpperCase().replace(/=+$/, "").replace(/\s/g, "");
  let bits = "";
  for (let i = 0; i < cleaned.length; i++) {
    const val = alphabet.indexOf(cleaned[i]);
    if (val === -1) throw new Error(`Invalid base32 char: ${cleaned[i]}`);
    bits += val.toString(2).padStart(5, "0");
  }
  const bytes = Buffer.alloc(Math.floor(bits.length / 8));
  for (let i = 0; i < bytes.length; i++) {
    bytes[i] = parseInt(bits.substring(i * 8, i * 8 + 8), 2);
  }
  const counter = Math.floor(timeMs / 1000 / 30);
  const buf = Buffer.alloc(8);
  buf.writeBigUInt64BE(BigInt(counter), 0);
  const digest = createHmac("sha1", bytes).update(buf).digest();
  const offset = digest[digest.length - 1] & 0x0f;
  const code =
    ((digest[offset] & 0x7f) << 24) |
    ((digest[offset + 1] & 0xff) << 16) |
    ((digest[offset + 2] & 0xff) << 8) |
    (digest[offset + 3] & 0xff);
  return (code % 1_000_000).toString().padStart(6, "0");
}

function passwordGrantBody(username) {
  const params = new URLSearchParams({ grant_type: "password", client_id: "coop-erp-web", username, password: "dev", scope: "openid" });
  if (username === "fed-officer") {
    params.set("totp", generateTotp(FED_OFFICER_TOTP_SECRET));
  }
  return params;
}

const tokens = {};

async function signIn(username) {
  const response = await fetch(`${KEYCLOAK}/realms/coop/protocol/openid-connect/token`, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: passwordGrantBody(username)
  });
  const token = (await json(response)).access_token;
  expect(token, `${username}: no access token (HTTP ${response.status})`);
  return token;
}

let failures = 0;

async function check(name, body) {
  try {
    await body();
    console.log(`  ok    ${name}`);
  } catch (error) {
    failures++;
    console.log(`  FAIL  ${name}\n        ${error.message}`);
  }
}

function expect(condition, message) {
  if (!condition) {
    throw new Error(message);
  }
}

const json = async (response) => {
  const text = await response.text();
  try {
    return JSON.parse(text);
  } catch {
    throw new Error(`expected JSON, got HTTP ${response.status}: ${text.slice(0, 200)}`);
  }
};

// As the user whose home the entity is: the MPCS administrator for the MPCS, the Federation
// officer (OWN) for the Federation, the Federation administrator for the federation view.
const scope = (entity, extra = {}) => ({
  Authorization: `Bearer ${entity === MPCS ? tokens.mpcsAdmin : tokens.fedOfficer}`,
  "X-Scope-Entity": entity,
  ...extra
});
const federationView = () => ({ Authorization: `Bearer ${tokens.fedAdmin}`, "X-Scope-Entity": FEDERATION });

function register(textEn, key, headers) {
  return fetch(GREETINGS, {
    method: "POST",
    headers: { "Content-Type": "application/json", "Idempotency-Key": key, ...headers },
    body: JSON.stringify({ textEn })
  });
}

console.log(`Smoke test of ${BACKEND}${TWO_INSTANCES ? " (two instances behind nginx)" : ""}`);

await check("backend is healthy (so the database is migrated)", async () => {
  const health = await json(await fetch(`${BACKEND}/actuator/health`));
  expect(health.status === "UP", `health is ${JSON.stringify(health)}`);
});

await check("readiness probe and metrics answer (17A S0-02: health and metrics)", async () => {
  const readiness = await json(await fetch(`${BACKEND}/actuator/health/readiness`));
  expect(readiness.status === "UP", `readiness is ${JSON.stringify(readiness)}`);
  const metrics = await fetch(`${BACKEND}/actuator/prometheus`);
  expect(metrics.status === 200, `/actuator/prometheus answered HTTP ${metrics.status}`);
  expect((await metrics.text()).includes("jvm_memory_used_bytes"), "no JVM metrics in the Prometheus output");
});

await check("web client answers", async () => {
  const response = await fetch(`${WEB}/hello`);
  expect(response.status === 200, `HTTP ${response.status}`);
  expect((await response.text()).includes('id="root"'), "the page has no root element");
});

await check("dev realm issues a token with the scope claims, for each dev user", async () => {
  for (const [user, entity, language] of [["fed-admin", FEDERATION, "en"], ["mpcs-admin", MPCS, "si"], ["cashier", MPCS, "ta"]]) {
    const response = await fetch(`${KEYCLOAK}/realms/coop/protocol/openid-connect/token`, {
      method: "POST",
      headers: { "Content-Type": "application/x-www-form-urlencoded" },
      body: passwordGrantBody(user)
    });
    const token = (await json(response)).access_token;
    expect(token, `${user}: no access token (HTTP ${response.status})`);
    const claims = JSON.parse(Buffer.from(token.split(".")[1], "base64url").toString("utf8"));
    expect(claims.ent === entity, `${user}: claim ent is ${claims.ent}`);
    expect(claims.lang === language, `${user}: claim lang is ${claims.lang}`);
    expect(Array.isArray(claims.roles) && claims.roles.includes(user), `${user}: claim roles is ${JSON.stringify(claims.roles)}`);
  }
});

await check("the smoke users sign in (K-02: every request carries a token)", async () => {
  tokens.mpcsAdmin = await signIn("mpcs-admin");
  tokens.fedOfficer = await signIn("fed-officer");
  tokens.fedAdmin = await signIn("fed-admin");
});

await check("an entity sees its own seeded greetings", async () => {
  const greetings = await json(await fetch(GREETINGS, { headers: scope(MPCS) }));
  const texts = greetings.map((g) => g.textEn);
  expect(texts.includes("Welcome from the society"), `seed row missing; got ${JSON.stringify(texts)}`);
  expect(!texts.includes("Welcome from the Federation"), "the MPCS can see the Federation's greeting");
});

await check("without a token the API refuses and says to sign in", async () => {
  const response = await fetch(GREETINGS);
  const problem = await json(response);
  expect(response.status === 401 && problem.code === "auth.required", `HTTP ${response.status}: ${JSON.stringify(problem)}`);
});

await check("the federation view sees every entity", async () => {
  const greetings = await json(await fetch(GREETINGS, { headers: federationView() }));
  const texts = greetings.map((g) => g.textEn);
  expect(texts.includes("Welcome from the society") && texts.includes("Welcome from the Federation"), `got ${JSON.stringify(texts)}`);
});

await check("a greeting can be registered, in UTC, and read back", async () => {
  const text = `Smoke ${crypto.randomUUID()}`;
  const response = await register(text, crypto.randomUUID(), scope(MPCS));
  const created = await json(response);
  expect(response.status === 201, `HTTP ${response.status}: ${JSON.stringify(created)}`);
  expect(/Z$/.test(created.createdAt), `createdAt is not UTC: ${created.createdAt}`);
  expect(Math.abs(Date.now() - Date.parse(created.createdAt)) < 10 * 60 * 1000, `createdAt is not now: ${created.createdAt}`);
  const again = await fetch(`${GREETINGS}/${created.id}`, { headers: scope(MPCS) });
  expect(again.status === 200, `read back gave HTTP ${again.status}`);
  const other = await fetch(`${GREETINGS}/${created.id}`, { headers: scope(FEDERATION) });
  expect(other.status === 404, `another entity got HTTP ${other.status}, expected 404`);
});

await check("a duplicate is refused, with the message in the caller's language", async () => {
  const text = `Smoke duplicate ${crypto.randomUUID()}`;
  await register(text, crypto.randomUUID(), scope(MPCS));
  const response = await register(text, crypto.randomUUID(), scope(MPCS, { "Accept-Language": "ta" }));
  const problem = await json(response);
  expect(response.status === 422 && problem.code === "hello.greeting.duplicate", `HTTP ${response.status}: ${JSON.stringify(problem)}`);
  expect(/[஀-௿]/.test(problem.title), `title is not Tamil: ${problem.title}`);
});

await check("a request without an Idempotency-Key is refused", async () => {
  const response = await fetch(GREETINGS, {
    method: "POST",
    headers: { "Content-Type": "application/json", ...scope(MPCS) },
    body: JSON.stringify({ textEn: "no key" })
  });
  expect(response.status === 400 && (await json(response)).code === "idempotency.key_required", `HTTP ${response.status}`);
});

if (TWO_INSTANCES) {
  await check("nginx alternates between two backend instances", async () => {
    const upstreams = new Set();
    for (let i = 0; i < 8; i++) {
      const response = await fetch(`${BACKEND}/actuator/health`);
      upstreams.add(response.headers.get("x-upstream"));
    }
    upstreams.delete(null);
    expect(upstreams.size === 2, `saw ${upstreams.size} instance(s): ${[...upstreams].join(", ") || "no X-Upstream header"}`);
  });
}

await check(
  TWO_INSTANCES
    ? "the same Idempotency-Key replays across two backend instances"
    : "a retry with the same Idempotency-Key returns the same greeting",
  async () => {
    const text = `Smoke retry ${crypto.randomUUID()}`;
    const key = crypto.randomUUID();
    const headers = scope(MPCS);

    const firstResponse = await register(text, key, headers);
    const firstUpstream = firstResponse.headers.get("x-upstream");
    const first = await json(firstResponse);

    expect(firstResponse.status === 201, `first HTTP ${firstResponse.status}: ${JSON.stringify(first)}`);

    // Round robin alone does not send the retry to the other instance: nginx's own compose
    // healthcheck goes through the same upstream every five seconds, and when it lands between
    // our two requests the retry comes back to the first instance. So we replay until the other
    // instance answers; every replay on the way must also return the same greeting.
    const seen = [];
    let retryUpstream = firstUpstream;
    for (let attempt = 0; attempt < (TWO_INSTANCES ? 6 : 1); attempt++) {
      const retryResponse = await register(text, key, headers);
      retryUpstream = retryResponse.headers.get("x-upstream");
      const retry = await json(retryResponse);
      seen.push(retryUpstream);

      expect(retryResponse.status === 201, `retry HTTP ${retryResponse.status}: ${JSON.stringify(retry)}`);
      expect(first.id && first.id === retry.id, `first ${first.id}, retry ${retry.id ?? JSON.stringify(retry)}`);

      if (!TWO_INSTANCES || retryUpstream !== firstUpstream) {
        break;
      }
    }

    if (TWO_INSTANCES) {
      expect(firstUpstream && retryUpstream, "missing X-Upstream header");
      expect(firstUpstream !== retryUpstream, `every retry stayed on ${firstUpstream}: ${seen.join(", ")}`);
    }
  }
);

console.log(failures === 0 ? "Smoke test passed" : `Smoke test FAILED: ${failures} check(s)`);
process.exit(failures === 0 ? 0 : 1);
