package lk.coopfed.knoweb.kernel.api;

import java.util.Set;

/**
 * Owning module callback invoked by {@link DocumentBundleHandler} inside the ingestion
 * transaction after the document header, lines, links, state history and attachment references
 * have been persisted in the kernel document base (19A section 8; 24A section 7.4).
 *
 * <p>Because {@code kernel.document.issued_at} is updated within the active transaction before
 * this hook runs, {@code kernel.document_open_for_write(document_id)} evaluates true for extension
 * tables owned by the module ({@code doc_grn}, {@code doc_receipt}, etc.). Any runtime exception
 * thrown here rolls back the entire ingestion transaction atomically.
 */
public interface DocumentPostIngestHook {

    /** Document type code owned by this module (for example {@code GRN} or {@code RCT}). */
    String docTypeCode();

    /**
     * Base sync event types (without {@code .vN} suffix, for example {@code grn.confirmed}) handled
     * by this hook; an empty set matches every bundle event carrying {@link #docTypeCode()}.
     */
    default Set<String> eventTypes() {
        return Set.of();
    }

    /**
     * Applies module-specific extension rows, business validations (flagging anomalies rather than
     * refusing till facts), stock/batch registration, and canonical domain events inside the kernel
     * bundle ingestion transaction.
     */
    void afterIngest(IngestedDocumentBundle bundle, ScopeContext scope);
}
