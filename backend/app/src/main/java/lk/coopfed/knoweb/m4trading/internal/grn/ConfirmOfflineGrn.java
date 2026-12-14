package lk.coopfed.knoweb.m4trading.internal.grn;

import lk.coopfed.knoweb.kernel.api.IngestedDocumentBundle;

/**
 * Internal command invoked by {@link GrnPostIngestHook} inside the kernel's bundle ingestion
 * transaction (24A section 7.4; CR-19A-6).
 */
record ConfirmOfflineGrn(IngestedDocumentBundle bundle) {}
