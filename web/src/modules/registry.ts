// The list of the modules of the web client. This is the ONE place a module is registered:
// one import line and one entry line, and `make new-module` writes both. The shell reads the
// list (router.tsx for the routes, shell/nav/Navigation.tsx for the navigation); a module
// developer never edits the shell (17A section 7).
//
// The order of this list is the order of the navigation.

import type { ModuleDefinition } from "../shell/modules/ModuleDefinition";
import { resolveConfig } from "../shell/runtimeConfig";
import { helloModule } from "./hello/module";
import { pricingModule } from "./m3pricing/module";
import { partyModule } from "./m1party/module";
import { catalogueModule } from "./m2catalogue/module";
import { inventoryModule } from "./m5inventory/module";
import { tradingModule } from "./m4trading/module";
import { posModule } from "./m6pos/module";
import { reportingModule, financeModule } from "./m8reporting/module";
import { customersModule } from "./m7customers/module";
import { integrationModule } from "./m9integration/module";
// new-module:import (make new-module adds a line above this one; keep the comment)

export const MODULES: ModuleDefinition[] = [
  helloModule,
  pricingModule,
  partyModule,
  catalogueModule,
  inventoryModule,
  tradingModule,
  posModule,
  reportingModule,
  financeModule,
  customersModule,
  integrationModule,
  // new-module:entry (make new-module adds a line above this one; keep the comment)
];

/**
 * Returns the active modules for the current deployment profile.
 * When in production profile (profile=prod or hideHello=true), the hello sample module is excluded.
 */
export function activeModules(
  modules: ModuleDefinition[] = MODULES,
  config: { profile?: string; hideHello?: boolean } = resolveConfig()
): ModuleDefinition[] {
  if (config.hideHello === true || config.profile === "prod" || config.profile === "production") {
    return modules.filter((m) => m.id !== "hello");
  }
  return modules;
}
