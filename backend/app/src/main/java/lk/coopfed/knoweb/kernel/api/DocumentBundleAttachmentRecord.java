package lk.coopfed.knoweb.kernel.api;

import java.time.Instant;
import java.util.UUID;

/**
 * An attachment reference persisted with an offline document bundle in
 * {@code kernel.document_attachment} (19A section 8 and 9; 24A section 7.4). Bytes arrive
 * asynchronously via pre-signed PUT and are verified by {@code AttachmentVerifier}.
 */
public record DocumentBundleAttachmentRecord(
        UUID attachmentId,
        UUID documentId,
        String objectKey,
        String contentHash,
        String contentType,
        String status,
        Instant capturedAt,
        UUID capturedBy,
        UUID deviceId,
        Instant uploadExpiresAt) {}
