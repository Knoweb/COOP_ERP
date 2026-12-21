import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { messages } from "../../shell/i18n/messages";
import type { Role } from "./adminApi";
import { RolesPage } from "./RolesPage";

const ownRole: Role = {
  roleId: "0190f0de-0000-7000-8000-000000000301",
  ownerEntityId: "e1",
  nameEn: "Demo: accounts",
  template: false,
  roleClass: "OWN",
  templateUpdated: false,
  version: 1,
  status: "ACTIVE",
  permissions: [{ permissionCode: "bil.invoice.issue" }]
};

const retiredTemplate: Role = {
  roleId: "0190f0de-0000-7000-8000-000000000302",
  ownerEntityId: null,
  nameEn: "Retired cashier template",
  template: true,
  roleClass: "FEDERATION_VIEW",
  templateUpdated: false,
  version: 1,
  status: "RETIRED",
  permissions: [{ permissionCode: "pos.receipt.issue" }]
};

const api = {
  listRoles: vi.fn(async () => [ownRole, retiredTemplate])
};

vi.mock("./adminApi", () => ({ useAdminApi: () => api }));

const text = (id: string) => (messages.en as Record<string, string>)[id];

function renderRoles() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={client}>
      <IntlProvider locale="en" messages={messages.en}>
        <MemoryRouter>
          <RolesPage />
        </MemoryRouter>
      </IntlProvider>
    </QueryClientProvider>
  );
}

describe("RolesPage dropdown filters", () => {
  beforeEach(() => vi.clearAllMocks());
  afterEach(cleanup);

  it("opens CustomSelect menus for Role Type and Status without a wrapping label and filters roles", async () => {
    const { container } = renderRoles();

    expect(await screen.findByText("Accounts")).toBeTruthy();
    expect(screen.getByText("Retired Cashier Template")).toBeTruthy();

    const controls = container.querySelectorAll(".roles-filter-bar__control");
    expect(controls).toHaveLength(2);
    controls.forEach((control) => {
      expect(control.querySelector("label .custom-dropdown")).toBeNull();
    });

    const triggers = container.querySelectorAll<HTMLButtonElement>(".roles-filter-bar .custom-dropdown__trigger");
    expect(triggers).toHaveLength(2);

    // Filter by Role Type -> Own roles
    fireEvent.click(triggers[0]);
    const typeMenu = controls[0].querySelector<HTMLUListElement>(".custom-dropdown__menu");
    expect(typeMenu).toBeTruthy();
    const ownOption = Array.from(typeMenu!.querySelectorAll<HTMLLIElement>('[role="option"]')).find(
      (el) => el.textContent?.includes(text("party.roles.filter.type.own"))
    );
    expect(ownOption).toBeTruthy();
    fireEvent.click(ownOption!);

    expect(screen.getByText("Accounts")).toBeTruthy();
    expect(screen.queryByText("Retired Cashier Template")).toBeNull();

    // Combine with Status -> Retired (yields empty match), then verify Status menu renders styled options
    fireEvent.click(triggers[1]);
    const statusMenu = controls[1].querySelector<HTMLUListElement>(".custom-dropdown__menu");
    expect(statusMenu).toBeTruthy();
    const retiredOption = Array.from(statusMenu!.querySelectorAll<HTMLLIElement>('[role="option"]')).find(
      (el) => el.textContent?.includes(text("party.roles.status.RETIRED"))
    );
    expect(retiredOption).toBeTruthy();
    fireEvent.click(retiredOption!);

    expect(screen.getByText(text("party.roles.no_match"))).toBeTruthy();
  });
});
