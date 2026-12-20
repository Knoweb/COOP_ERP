// Everything the end-to-end tests need to know about the running stack: the three development
// users, where the web client and the identity server are, and how a test signs in.
//
// One file, so that no address, user name or password is scattered over the specs. Every value
// is read from the environment with the default of the local stack, so the same tests run
// against `make up`, against `make up-2` (the addresses are the same) and against another
// deployment by setting E2E_WEB and E2E_OIDC_AUTHORITY.
//
// About the password: `dev` is the development fixture committed in infra/compose/realm-dev.json
// and printed by `make up`. It is not a secret; the realm is imported again on every start and
// exists only on a developer machine and on the pipeline runner. Test code is the one place in
// this repository that may type it, and this is that place.

import { createHmac } from "node:crypto";
import { expect, type Page } from "@playwright/test";
import { messages, type Locale } from "../../src/shell/i18n/messages";

export const WEB = process.env.E2E_WEB ?? "http://localhost:5173";
export const OIDC_AUTHORITY = process.env.E2E_OIDC_AUTHORITY ?? "http://localhost:8085/realms/coop";
const PASSWORD = process.env.E2E_PASSWORD ?? "dev";

/** A development user of the realm, with the facts its token carries (claims ent, cls, lang). */
export type DevUser = {
  username: string;
  /** First and last name of the realm user: what the scope banner shows. */
  displayName: string;
  /** The language the screen must be in, from the `lang` claim. */
  locale: Locale;
  /** The policy class the scope banner must name, from the `cls` claim. */
  policyClass: "OWN" | "FEDERATION_VIEW";
  /** The realm password when it is not the development one (the demo users of docs/DEMO.md). */
  password?: string;
  /** Base32-encoded TOTP secret for users with pre-seeded OTP credentials in realm-dev.json. */
  totpSecret?: string;
};

/**
 * The demo users of docs/DEMO.md (DEMO-01, `make demo-data`), whose password is the demo fixture
 * `demo` in infra/compose/realm-dev.json, as public as `dev`. Only the ones the phase 1 storyline
 * (web/e2e/trading.spec.ts) signs in as.
 */
function demoUser(username: string, displayName: string, locale: Locale): DevUser {
  return { username, displayName, locale, policyClass: "OWN", password: process.env.E2E_DEMO_PASSWORD ?? "demo" };
}

export const DEMO = {
  fedSales: demoUser("fed-sales", "Tharindu Silva", "en"),
  fedStores: demoUser("fed-stores", "Kamal Jayasinghe", "si"),
  fedAccounts: demoUser("fed-accounts", "Fathima Rizwan", "en"),
  d101Buyer: demoUser("d101-buyer", "Chaminda Rathnayake", "si"),
  d101Stores: demoUser("d101-stores", "Lasantha Herath", "si"),
  d101Accounts: demoUser("d101-accounts", "Dilani Wijesekara", "si"),
  m101Buyer: demoUser("m101-buyer", "Sandya Kumari", "si"),
  d102Accounts: demoUser("d102-accounts", "Priya Nadarajah", "ta"),
  m101Manager: demoUser("m101-manager", "Ruwan Dissanayake", "si"),
  m101Shop: demoUser("m101-shop", "Malani Gunawardena", "si"),
  m101Office: demoUser("m101-office", "Shanthi Wijeratne", "si"),
  m103Manager: demoUser("m103-manager", "Selvaraj Yogarajah", "ta")
};

/** The demo locations of phase 3 (seed/m1party/demo-parties.demo.sql). */
export const DEMO_LOCATIONS = {
  m101Stores: "0190f0de-0000-7000-8000-000000000131",
  m101TownShop: "0190f0de-0000-7000-8000-000000000132",
  m103PointPedroShop: "0190f0de-0000-7000-8000-000000000152"
};

export const FED_ADMIN: DevUser = {
  username: "fed-admin",
  displayName: "Federation Admin",
  locale: "en",
  policyClass: "FEDERATION_VIEW"
};

/**
 * The Federation acting for ITSELF (policy class OWN): the user the society register is for.
 * fed-admin above holds the FEDERATION_VIEW class, which sees every entity but may not
 * register, activate or suspend one (21A section 6: those commands need an OWN scope on the
 * Federation entity).
 */
export const FED_OFFICER: DevUser = {
  username: "fed-officer",
  displayName: "Federation Officer",
  locale: "en",
  policyClass: "OWN",
  totpSecret: "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"
};

export const MPCS_ADMIN: DevUser = {
  username: "mpcs-admin",
  displayName: "MPCS Admin",
  locale: "si",
  policyClass: "OWN"
};

export const CASHIER: DevUser = {
  username: "cashier",
  displayName: "Shop Cashier",
  locale: "ta",
  policyClass: "OWN"
};

export const ALL_DEV_USERS = [FED_ADMIN, FED_OFFICER, MPCS_ADMIN, CASHIER];

/**
 * The real text of a message id in the language of this user, taken from the catalogues the
 * application itself uses (web/src/shell/i18n/messages.ts). The tests assert on this and never
 * on a Sinhala or Tamil string typed into a spec: a text that changes in the catalogue must
 * change the assertion with it, and a text that is missing must fail here and not silently.
 *
 * Only messages without placeholders go through this helper; a message with {values} is
 * formatted by react-intl at run time and is asserted on in parts.
 */
export function textOf(user: DevUser, id: string): string {
  const text = messages[user.locale][id];
  if (text === undefined) {
    throw new Error(`The catalogue has no message "${id}" in ${user.locale}`);
  }
  return text;
}

/** The greeting rows of backend/app/src/main/resources/seed/hello/hello.dev.sql. */
export const SEED = {
  federationEn: "Welcome from the Federation",
  federationSi: "සම්මේලනයෙන් සාදරයෙන් පිළිගනිමු",
  societyEn: "Welcome from the society",
  societySi: "සමිතියෙන් සාදරයෙන් පිළිගනිමු",
  societyTa: "சங்கத்திலிருந்து வரவேற்கிறோம்"
};

/** Is the browser on the identity server's own sign-in page? */
export async function expectSignInPage(page: Page): Promise<void> {
  await page.waitForURL((url) => url.href.startsWith(OIDC_AUTHORITY));
  await expect(usernameBox(page)).toBeVisible();
}

/**
 * Type the development password on the identity server's page and wait until the browser is
 * back on the back office. The form is the identity server's, not ours, so it is found by the
 * roles and labels Keycloak gives it; the browser locale is fixed to English in
 * playwright.config.ts so that this page is always in English (the language of the back office
 * itself comes from the token and is what the tests check).
 */
export async function signIn(page: Page, user: DevUser): Promise<void> {
  await usernameBox(page).fill(user.username);
  // The name is anchored: beside the field the page also has a "Show password" button, and a
  // loose /password/ would match both.
  await page.getByRole("textbox", { name: /^password$/i }).fill(user.password ?? PASSWORD);
  await page.getByRole("button", { name: /sign in/i }).click();
  await page.waitForURL((url) => url.origin === new URL(WEB).origin);
}

/**
 * The whole way in: ask for a page of the back office as an anonymous visitor, land on the
 * sign-in page, sign in, and come back to the page that was asked for. Every test starts in a
 * fresh browser context, so there is never a session left over from another test.
 */
export async function openSignedIn(page: Page, user: DevUser, path: string): Promise<void> {
  await page.goto(path);
  await expectSignInPage(page);
  await signIn(page, user);
  await expect(page).toHaveURL(WEB + path);
}

/** Compute a 6-digit RFC 6238 TOTP code (SHA-1, 30s period) from a Base32 secret. */
export function generateTotp(base32Secret: string, timeMs: number = Date.now()): string {
  const alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
  const cleaned = base32Secret.toUpperCase().replace(/=+$/, "").replace(/\s/g, "");
  let bits = "";
  for (let i = 0; i < cleaned.length; i++) {
    const val = alphabet.indexOf(cleaned[i]);
    if (val === -1) throw new Error(`Invalid base32 character: ${cleaned[i]}`);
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

/**
 * Complete a Keycloak step-up authentication challenge (password if prompted, then TOTP code)
 * and wait until the browser returns to the back office.
 */
export async function completeStepUp(page: Page, user: DevUser): Promise<void> {
  await page.waitForURL((url) => url.href.startsWith(OIDC_AUTHORITY));
  const userInput = usernameBox(page);
  if (await userInput.isVisible()) {
    await userInput.fill(user.username);
    await page.getByRole("textbox", { name: /^password$/i }).fill(user.password ?? PASSWORD);
    await page.getByRole("button", { name: /sign in/i }).click();
  }
  const otpInput = page.getByRole("textbox", { name: /one-time code/i });
  await expect(otpInput).toBeVisible();
  if (!user.totpSecret) {
    throw new Error(`No totpSecret configured for ${user.username}`);
  }
  await otpInput.fill(generateTotp(user.totpSecret));
  await page.getByRole("button", { name: /sign in/i }).click();
  await page.waitForURL((url) => url.origin === new URL(WEB).origin);
}

/** The user-name field of the identity server's sign-in page: there, or nowhere. */
export function usernameBox(page: Page) {
  return page.getByRole("textbox", { name: /^username$/i });
}
