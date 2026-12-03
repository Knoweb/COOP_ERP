package lk.coopfed.knoweb.kernel.api;

/**
 * Ingests till-origin document bundles into the kernel document base ({@code kernel.document},
 * {@code kernel.document_line}, {@code kernel.document_state_history}, {@code kernel.document_link},
 * {@code kernel.document_attachment}) with {@code origin = OFFLINE} and delegates module-specific
 * follow-up to the owning {@link DocumentPostIngestHook} in one transaction (19A section 8).
 */
public interface DocumentBundleHandler {

    /**
     * Whether a sync bundle carrying {@code docTypeCode} and base {@code baseEventType} (without
     * version suffix) is routed through this handler during gateway ingestion.
     */
    boolean handles(String docTypeCode, String baseEventType);

    /**
     * Persists the offline document bundle atomically under {@code scope} and invokes the owning
     * module's {@link DocumentPostIngestHook} when registered.
     */
    IngestedDocumentBundle ingest(DocumentBundleCommand command, ScopeContext scope);
}
