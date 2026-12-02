import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { IntlProvider } from "react-intl";
import { MemoryRouter } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { messages } from "../../shell/i18n/messages";
import { GrantsPage } from "./GrantsPage";

const GRANTEE_ID = "0190f0de-0000-7000-8000-00000000aa01";
const ENTITY_1 = "0190f0de-0000-7000-8000-00000000ee01";
const ENTITY_2 = "0190f0de-0000-7000-8000-00000000ee02";

const grantExternalMock = vi.fn().mockResolvedValue({
  grantId: "0190f0de-0000-7000-8000-00000000gg01",
  granteeUserId: GRANTEE_ID,
  scopeEntityIds: [ENTITY_1, ENTITY_2],
  expiresAt: "2026-12-31T23:59:59Z",
  status: "ACTIVE"
});

vi.mock("./adminApi", () => ({
  useAdminApi: () => ({
    listGrants: vi.fn().mockResolvedValue({ items: [] }),
    listUsers: vi.fn().mockResolvedValue({
      items: [
        {
          userId: GRANTEE_ID,
          username: "ext.auditor",
          displayName: "External Auditor",
          userKind: "EXTERNAL",
          status: "ACTIVE"
        }
      ]
    }),
    grantExternalView: grantExternalMock,
    revokeExternalView: vi.fn()
  })
}));

vi.mock("./partyApi", () => ({
  usePartyApi: () => ({
    listSocieties: vi.fn().mockResolvedValue({
      items: [
        { entityId: ENTITY_1, entityCode: "MPCS-01", legalNameEn: "Colombo MPCS" },
        { entityId: ENTITY_2, entityCode: "MPCS-02", legalNameEn: "Kandy MPCS" }
      ]
    })
  })
}));

vi.mock("./CustomDatePicker", () => ({
  CustomDatePicker: ({ id, value, onChange, ariaLabel }: { id?: string; value: string; onChange: (v: string) => void; ariaLabel?: string }) => (
    <input id={id} aria-label={ariaLabel ?? "Until"} value={value} onChange={(e) => onChange(e.target.value)} />
  )
}));

function renderPage() {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } }
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <IntlProvider locale="en" messages={messages.en}>
        <MemoryRouter>
          <GrantsPage />
        </MemoryRouter>
      </IntlProvider>
    </QueryClientProvider>
  );
}

describe("GrantsPage", () => {
  beforeEach(() => {
    grantExternalMock.mockClear();
  });

  afterEach(() => {
    cleanup();
  });

  it("allows selecting multiple societies and submits all in scopeEntityIds", async () => {
    renderPage();

    await waitFor(() => {
      expect(screen.getByText("MPCS-01 Colombo MPCS")).toBeTruthy();
      expect(screen.getByText("MPCS-02 Kandy MPCS")).toBeTruthy();
    });

    // Select grantee
    const granteeSelect = screen.getByRole("combobox", { name: "External user" });
    fireEvent.change(granteeSelect, { target: { value: GRANTEE_ID } });

    // Select both societies via checkboxes
    const checkboxes = screen.getAllByRole("checkbox");
    expect(checkboxes.length).toBeGreaterThanOrEqual(2);
    fireEvent.click(checkboxes[0]);
    fireEvent.click(checkboxes[1]);

    // Fill date and reason
    const dateInput = screen.getByRole("textbox", { name: "Until" });
    fireEvent.change(dateInput, { target: { value: "2026-12-31" } });
    const reasonInput = screen.getByPlaceholderText("Reason");
    fireEvent.change(reasonInput, { target: { value: "Annual audit across two societies" } });

    const submitButton = screen.getByRole("button", { name: "Grant access" });
    fireEvent.submit(submitButton.closest("form")!);

    await waitFor(() => {
      expect(grantExternalMock).toHaveBeenCalledTimes(1);
    });
    expect(grantExternalMock.mock.calls[0][0].scopeEntityIds).toEqual([ENTITY_1, ENTITY_2]);
  });
});
