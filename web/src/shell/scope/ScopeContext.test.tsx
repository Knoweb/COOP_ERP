import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, render, screen } from "@testing-library/react";
import { IntlProvider } from "react-intl";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { PermissionsState } from "../auth/PermissionsContext";
import type { Session } from "../auth/session";
import { messages } from "../i18n/messages";
import { ScopeBanner } from "./ScopeBanner";
import { ScopeProvider } from "./ScopeContext";

let mockSession: (Session & { accessToken: string; signOut: () => void }) | null = null;
let mockPermissions: PermissionsState | null = null;

vi.mock("../auth/session", () => ({
  useSession: () => mockSession
}));

vi.mock("../auth/PermissionsContext", () => ({
  usePermissions: () => mockPermissions
}));

vi.mock("../api/client", () => ({
  useApiClient: () => ({
    GET: async () => ({ data: null })
  })
}));

function renderBanner() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <IntlProvider locale="en" messages={messages.en}>
      <QueryClientProvider client={client}>
        <ScopeProvider>
          <ScopeBanner />
        </ScopeProvider>
      </QueryClientProvider>
    </IntlProvider>
  );
}

describe("ScopeProvider and ScopeBanner", () => {
  afterEach(cleanup);

  it("shows the no-scope warning when /v1/session resolves NONE despite a JWT ent/cls claim", () => {
    mockSession = {
      userId: "u-none",
      displayName: "test-user3",
      entityId: "0190f000-0000-7000-8000-000000000001",
      policyClass: "OWN",
      language: "en",
      accessToken: "token",
      signOut: () => {}
    };
    mockPermissions = {
      policyClass: "NONE",
      permissions: [],
      failed: false,
      activeScope: null
    };

    renderBanner();

    const alert = screen.getByRole("alert");
    expect(alert.textContent).toContain(messages.en["shell.scope.none.title"]);
    expect(screen.queryByText(/is acting for/i)).toBeNull();
  });

  it("shows the acting-for banner when /v1/session resolves OWN scope", () => {
    mockSession = {
      userId: "u-own",
      displayName: "Shanthi Wijeratne",
      entityId: "0190f0de-0000-7000-8000-0000000000e3",
      policyClass: "OWN",
      language: "en",
      accessToken: "token",
      signOut: () => {}
    };
    mockPermissions = {
      policyClass: "OWN",
      permissions: ["cus.customer.view"],
      failed: false,
      activeScope: {
        entityId: "0190f0de-0000-7000-8000-0000000000e3",
        locationId: null
      }
    };

    renderBanner();

    expect(screen.queryByRole("alert")).toBeNull();
    expect(screen.getByRole("region").textContent).toContain("Shanthi Wijeratne");
  });
});
