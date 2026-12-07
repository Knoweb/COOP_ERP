// The resolved permission set of the signed-in user, read from the server once per token.
//
// GET /v1/session (openapi/session.yaml; decided 27 September 2026, CR-19A-9) answers who the
// caller is, the scopes they hold, and the permissions the kernel resolved for the active
// scope. The shell keeps that answer here; permissions.ts asks it. A renewed token reads it
// again (a role change or a revoked grant then shows within the token's lifetime), and the
// step-up replay's invalidation of every query re-reads it as well.
//
// Three states, and every screen must survive each: not read yet (null: show nothing that
// depends on a permission, say that the answer is on its way), read (the set), and failed (an
// empty set, said loudly by Navigation and RequirePermission through `failed`). Failed is the
// safe side: the server refuses what the user may not do anyway.

import { createContext, useContext, useMemo, type ReactNode } from "react";
import { useQuery } from "@tanstack/react-query";
import { ApiProblem, SCOPE_UNNAMED, useApiClient } from "../api/client";
import type { paths } from "../../generated/session";
import type { PermissionSet } from "./permissions";
import { useSession } from "./session";

export type PermissionsState = PermissionSet & {
  /** True when the read failed: the set is empty because nothing is known, not because nothing is held. */
  failed: boolean;
  /**
   * The scope the server resolved the set in. For a user who holds one place only (the stores of
   * one warehouse) it names that location, which the ScopeProvider then sends on every request.
   */
  activeScope?: { entityId: string; locationId?: string | null } | null;
};

/** null while the set is being read; a provider is always there inside RequireLogin (App.tsx). */
export const PermissionsContext = createContext<PermissionsState | null | undefined>(undefined);

// A convenience of this browser only: storage may be missing or refused, and then the refusal
// is simply met again.
function remembered(key: string): boolean {
  try {
    return window.localStorage.getItem(key) === "1";
  } catch {
    return false;
  }
}

function remember(key: string): void {
  try {
    window.localStorage.setItem(key, "1");
  } catch {
    // nothing to do
  }
}

/** Put once around the pages by App, inside RequireLogin and the QueryClientProvider. */
export function PermissionsProvider({ children }: { children: ReactNode }) {
  const session = useSession();
  const api = useApiClient<paths>();
  const accessToken = session?.accessToken ?? null;

  const query = useQuery({
    queryKey: ["session", accessToken],
    enabled: accessToken !== null,
    // The set is re-read on a new token or when every query is invalidated (StepUpReplay),
    // not on focus: a permission changes rarely, and the server checks every request anyway.
    refetchOnWindowFocus: false,
    retry: 1,
    queryFn: async () => {
      let data;
      // A user who holds one place only (the stores of one warehouse) holds no entity-wide scope,
      // so naming the entity alone is refused (400 scope.invalid) and the read is asked again with
      // no scope, when the server takes the one they hold. The browser remembers that answer for
      // the user, so the refusal is met once, not on every page load. Everybody else names the
      // entity: asked with no scope, a Federation user may be given another of its scopes.
      const unnamedKey = `coop-erp.session.unnamed.${session?.userId ?? ""}`;
      if (remembered(unnamedKey)) {
        ({ data } = await api.GET("/v1/session", { headers: { [SCOPE_UNNAMED]: "1" } }));
      } else {
        try {
          ({ data } = await api.GET("/v1/session"));
        } catch (error) {
          if (!(error instanceof ApiProblem && error.problem.code === "scope.invalid")) {
            throw error;
          }
          ({ data } = await api.GET("/v1/session", { headers: { [SCOPE_UNNAMED]: "1" } }));
          remember(unnamedKey);
        }
      }
      if (!data) {
        throw new Error("GET /v1/session answered without a body");
      }
      return data;
    }
  });

  const state = useMemo<PermissionsState | null>(() => {
    if (query.data) {
      // A user with zero role assignments and zero external grants has no scope in the kernel,
      // even if a dev token carries `cls: "OWN"` (ISO-09).
      const noScope =
        query.data.policyClass === "NONE" ||
        (!query.data.activeScope &&
          Array.isArray(query.data.scopes) &&
          query.data.scopes.length === 0 &&
          (query.data.grantedEntities?.length ?? 0) === 0 &&
          query.data.permissions.length === 0);
      return {
        policyClass: noScope ? "NONE" : query.data.policyClass,
        permissions: query.data.permissions,
        failed: false,
        activeScope: query.data.activeScope ?? null
      };
    }
    if (query.isError) {
      return { policyClass: session?.policyClass ?? "NONE", permissions: [], failed: true };
    }
    return null;
  }, [query.data, query.isError, session?.policyClass]);

  return <PermissionsContext.Provider value={state}>{children}</PermissionsContext.Provider>;
}

/**
 * The resolved permission set, or null while it is being read. Outside a PermissionsProvider
 * (a unit test of a screen) it is null too: nothing permission-dependent shows, and the test
 * that wants a button wraps the screen in a provider or mocks this hook.
 */
export function usePermissions(): PermissionsState | null {
  const state = useContext(PermissionsContext);
  return state ?? null;
}
