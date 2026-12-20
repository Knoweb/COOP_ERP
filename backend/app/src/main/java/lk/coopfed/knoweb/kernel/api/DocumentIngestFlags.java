package lk.coopfed.knoweb.kernel.api;

import java.util.UUID;

/**
 * Anomalies observed while ingesting a till-origin document bundle (AGENTS.md: apply and flag,
 * never refuse a till fact for a business reason; doc 32 section 8; CR-19A-11).
 */
public record DocumentIngestFlags(
        NumberingService.Outcome seriesOutcome,
        Long seriesNextNumberBefore,
        boolean seriesMissing,
        boolean duplicateNumber,
        UUID duplicateOfDocumentId,
        boolean locationMismatch,
        boolean ownerMismatch,
        boolean counterpartyMissing,
        boolean numberJumped,
        boolean referenceMissing,
        boolean linkTargetMissing,
        boolean replayContentDiffers) {

    /** Whether any anomaly was flagged on ingestion (beyond clean application). */
    public boolean anyFlagged() {
        return seriesMissing
                || seriesOutcome == NumberingService.Outcome.FOREIGN
                || seriesOutcome == NumberingService.Outcome.UNKNOWN
                || duplicateNumber
                || locationMismatch
                || ownerMismatch
                || counterpartyMissing
                || numberJumped
                || referenceMissing
                || linkTargetMissing
                || replayContentDiffers;
    }
}
