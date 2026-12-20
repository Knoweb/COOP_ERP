package lk.coopfed.knoweb.kernel.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * The persisted result of ingesting a till-origin document bundle (19A section 8), handed to the
 * owning module's {@link DocumentPostIngestHook} inside the same transaction.
 */
public record IngestedDocumentBundle(
        UUID eventId,
        String eventType,
        long deviceSeq,
        Instant occurredAt,
        LocalDateTime occurredLocal,
        String engineVersion,
        Long snapshotVersion,
        DocumentRecord document,
        List<DocumentLineRecord> lines,
        List<DocumentLinkRecord> links,
        List<DocumentStateHistoryRecord> stateHistory,
        List<DocumentBundleAttachmentRecord> attachments,
        JsonNode payload,
        DocumentIngestFlags flags,
        boolean duplicate) {}
