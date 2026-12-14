package lk.coopfed.knoweb.kernel.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Input envelope and payload handed to {@link DocumentBundleHandler#ingest} (19A section 8; doc 32
 * section 3.1).
 */
public record DocumentBundleCommand(
        UUID eventId,
        String eventType,
        Instant occurredAt,
        LocalDateTime occurredLocal,
        long deviceSeq,
        String engineVersion,
        Long snapshotVersion,
        String contentHash,
        JsonNode payload) {}
