package lk.coopfed.knoweb.kernel.internal.sync;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lk.coopfed.knoweb.kernel.api.AuditFacade;
import lk.coopfed.knoweb.kernel.api.DocumentBaseRepository;
import lk.coopfed.knoweb.kernel.api.DocumentBundleAttachmentRecord;
import lk.coopfed.knoweb.kernel.api.DocumentBundleCommand;
import lk.coopfed.knoweb.kernel.api.DocumentBundleHandler;
import lk.coopfed.knoweb.kernel.api.DocumentIngestFlags;
import lk.coopfed.knoweb.kernel.api.DocumentIssued;
import lk.coopfed.knoweb.kernel.api.DocumentLineRecord;
import lk.coopfed.knoweb.kernel.api.DocumentLinkRecord;
import lk.coopfed.knoweb.kernel.api.DocumentOrigin;
import lk.coopfed.knoweb.kernel.api.DocumentPostIngestHook;
import lk.coopfed.knoweb.kernel.api.DocumentRecord;
import lk.coopfed.knoweb.kernel.api.DocumentStateHistoryRecord;
import lk.coopfed.knoweb.kernel.api.DocumentType;
import lk.coopfed.knoweb.kernel.api.DocumentTypes;
import lk.coopfed.knoweb.kernel.api.EventPublisher;
import lk.coopfed.knoweb.kernel.api.Ids;
import lk.coopfed.knoweb.kernel.api.IngestedDocumentBundle;
import lk.coopfed.knoweb.kernel.api.LinkType;
import lk.coopfed.knoweb.kernel.api.NumberingService;
import lk.coopfed.knoweb.kernel.api.PolicyClass;
import lk.coopfed.knoweb.kernel.api.ProblemException;
import lk.coopfed.knoweb.kernel.api.ScopeContext;
import lk.coopfed.knoweb.kernel.api.Subject;
import lk.coopfed.knoweb.kernel.internal.document.BundleHash;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Kernel ingestion handler for till-origin document bundles (19A section 8; K-08-F4). Persists
 * {@code kernel.document}, {@code kernel.document_line}, {@code kernel.document_state_history},
 * {@code kernel.document_link}, and {@code kernel.document_attachment} with {@code origin =
 * OFFLINE} inside a single transaction, advances {@link NumberingService#observeDeviceNumber},
 * records audit/flag trails, publishes {@link DocumentIssued}, and invokes the owning module's
 * {@link DocumentPostIngestHook}.
 */
@Component
public class KernelDocumentBundleHandler implements DocumentBundleHandler {

    static final String AUDIT_INGESTED = "DOCUMENT_BUNDLE_INGESTED";
    static final String AUDIT_FLAGGED = "DOCUMENT_BUNDLE_FLAGGED";
    static final String AUDIT_NUMBER_DUPLICATED = "DOCUMENT_NUMBER_DUPLICATED";
    static final String AUDIT_REPLAY_DIFFERS = "DOCUMENT_REPLAY_DIFFERS";

    private static final String DRAFT_STATUS = "DRAFT";
    private static final String DEFAULT_ISSUED_STATUS = "ISSUED";
    private static final String GRN_DOC_TYPE = "GRN";

    private final JdbcTemplate jdbc;
    private final DocumentBaseRepository documents;
    private final DocumentTypes documentTypes;
    private final NumberingService numbering;
    private final AuditFacade audit;
    private final EventPublisher events;
    private final Clock clock;
    private final ZoneId businessZone;
    private final Map<String, DocumentPostIngestHook> exactHooks;
    private final Map<String, DocumentPostIngestHook> typeDefaultHooks;

    KernelDocumentBundleHandler(
            JdbcTemplate jdbc,
            DocumentBaseRepository documents,
            DocumentTypes documentTypes,
            NumberingService numbering,
            AuditFacade audit,
            EventPublisher events,
            Clock clock,
            @Value("${coop-erp.business-timezone}") String businessZone,
            List<DocumentPostIngestHook> hooks) {
        this.jdbc = jdbc;
        this.documents = documents;
        this.documentTypes = documentTypes;
        this.numbering = numbering;
        this.audit = audit;
        this.events = events;
        this.clock = clock;
        this.businessZone = ZoneId.of(businessZone);

        Map<String, DocumentPostIngestHook> byExact = new HashMap<>();
        Map<String, DocumentPostIngestHook> byDefault = new HashMap<>();
        for (DocumentPostIngestHook hook : hooks) {
            String typeCode = requireTypeCode(hook);
            Set<String> specificEvents = hook.eventTypes();
            if (specificEvents == null || specificEvents.isEmpty()) {
                DocumentPostIngestHook prev = byDefault.putIfAbsent(typeCode, hook);
                if (prev != null) {
                    throw new IllegalStateException("Duplicate default DocumentPostIngestHook for " + typeCode);
                }
            } else {
                for (String ev : specificEvents) {
                    String base = stripVersion(ev);
                    String key = typeCode + ":" + base;
                    DocumentPostIngestHook prev = byExact.putIfAbsent(key, hook);
                    if (prev != null) {
                        throw new IllegalStateException("Duplicate DocumentPostIngestHook for " + key);
                    }
                }
            }
        }
        this.exactHooks = Map.copyOf(byExact);
        this.typeDefaultHooks = Map.copyOf(byDefault);
    }

    @Override
    public boolean handles(String docTypeCode, String baseEventType) {
        if (docTypeCode == null || docTypeCode.isBlank()) {
            return false;
        }
        // Always route GRN bundles through the kernel document base (M5/M8 expect M4's GrnConfirmed
        // event rather than the raw till bundle); other doc types route here once their module
        // registers a DocumentPostIngestHook.
        return GRN_DOC_TYPE.equals(docTypeCode)
                || findHook(docTypeCode, baseEventType).isPresent();
    }

    /** Pre-validates structural shape and type registration without starting a rollback-only proxy. */
    void validate(DocumentBundleCommand command, ScopeContext scope) {
        if (scope == null || !isAllowedPolicyClass(scope.policyClass()) || scope.entityId() == null) {
            throw new ProblemException("document.bundle.scope_invalid");
        }
        parseAndValidate(command, scope);
    }

    @Override
    @Transactional
    public IngestedDocumentBundle ingest(DocumentBundleCommand command, ScopeContext scope) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("DocumentBundleHandler.ingest requires an active transaction");
        }
        if (scope == null || !isAllowedPolicyClass(scope.policyClass()) || scope.entityId() == null) {
            throw new ProblemException("document.bundle.scope_invalid");
        }

        ParsedBundle parsed = parseAndValidate(command, scope);

        // Lock if already stored to make duplicate replays idempotent without inserting twice.
        Optional<ExistingHeader> existing = lockExistingHeader(parsed.documentId());
        if (existing.isPresent()) {
            return handleReplay(parsed, existing.get(), scope);
        }

        NumberingCheck numberingCheck = checkAndObserveSeries(parsed, scope);
        ReferenceResolution refs = resolveReferences(parsed);
        DocumentRecord persisted = persistBundle(parsed, numberingCheck, refs);

        DocumentIngestFlags flags = new DocumentIngestFlags(
                numberingCheck.outcome(),
                numberingCheck.nextNumberBefore(),
                !numberingCheck.seriesKnown(),
                numberingCheck.duplicateOfDocumentId() != null,
                numberingCheck.duplicateOfDocumentId(),
                parsed.locationMismatch(),
                parsed.ownerMismatch(),
                parsed.counterpartyMissing(),
                numberingCheck.numberJumped(),
                refs.referenceMissing(),
                refs.linkTargetMissing(),
                false);

        recordAudit(parsed, persisted, flags, scope);
        events.publish(new DocumentIssued(
                persisted.id(),
                persisted.docTypeCode(),
                persisted.docNumberDisplay(),
                persisted.ownerEntityId(),
                persisted.counterpartyEntityId()));

        IngestedDocumentBundle ingested = new IngestedDocumentBundle(
                parsed.eventId(),
                parsed.eventType(),
                parsed.deviceSeq(),
                parsed.occurredAt(),
                parsed.occurredLocal(),
                parsed.engineVersion(),
                parsed.snapshotVersion(),
                persisted,
                refs.lines(),
                refs.links(),
                parsed.stateHistory(),
                parsed.attachments(),
                parsed.payload(),
                flags,
                false);

        findHook(parsed.docType().code(), stripVersion(parsed.eventType()))
                .ifPresent(hook -> hook.afterIngest(ingested, scope));

        return ingested;
    }

    private Optional<DocumentPostIngestHook> findHook(String docTypeCode, String baseEventType) {
        if (baseEventType != null) {
            DocumentPostIngestHook exact = exactHooks.get(docTypeCode + ":" + stripVersion(baseEventType));
            if (exact != null) {
                return Optional.of(exact);
            }
        }
        return Optional.ofNullable(typeDefaultHooks.get(docTypeCode));
    }

    private ParsedBundle parseAndValidate(DocumentBundleCommand command, ScopeContext scope) {
        if (command == null || command.payload() == null || !command.payload().isObject()) {
            throw invalidBundle("payload is missing or not an object");
        }
        if (command.eventId() == null) {
            throw invalidBundle("eventId is required");
        }
        if (command.eventType() == null || command.eventType().isBlank()) {
            throw invalidBundle("eventType is required");
        }
        JsonNode payload = command.payload();
        JsonNode doc = payload.get("document");
        if (doc == null || !doc.isObject()) {
            throw invalidBundle("payload.document is missing or not an object");
        }

        UUID documentId = requiredUuid(doc, "document_id", "document.document_id");
        String docTypeCode = requiredText(doc, "doc_type_code", "document.doc_type_code");
        DocumentType docType = documentTypes
                .find(docTypeCode)
                .orElseThrow(() -> new ProblemException("document.type_unknown", Map.of("docTypeCode", docTypeCode)));

        String declaredHash = firstNonBlank(command.contentHash(), text(payload, "content_hash"));
        if (declaredHash == null) {
            throw invalidBundle("content_hash is required");
        }
        String computedHash;
        try {
            computedHash = BundleHash.of(doc, payload.get("lines"));
        } catch (RuntimeException ex) {
            throw invalidBundle("document canonical hash could not be computed: " + ex.getMessage());
        }
        if (!computedHash.equalsIgnoreCase(declaredHash.strip())) {
            throw invalidBundle("content_hash does not match document canonical hash");
        }

        String originRaw = text(doc, "origin");
        if (originRaw != null && !DocumentOrigin.OFFLINE.name().equals(originRaw)) {
            throw invalidBundle("document.origin must be OFFLINE");
        }

        UUID seriesId = optionalUuid(doc, "series_id", "document.series_id");
        Long docNumber = longValue(doc, "doc_number", "document.doc_number");
        if (docNumber == null || docNumber < 1) {
            throw invalidBundle("document.doc_number must be at least 1");
        }
        String docNumberDisplay = requiredText(doc, "doc_number_display", "document.doc_number_display");
        if (docNumberDisplay.length() > 40) {
            throw invalidBundle("document.doc_number_display exceeds 40 characters");
        }
        Instant issuedAt = requiredInstant(doc, "issued_at", "document.issued_at");
        LocalDate businessDate = requiredDate(doc, "business_date", "document.business_date");
        LocalDateTime issuedLocal = optionalLocalDateTime(doc, "issued_local", issuedAt);

        UUID payloadOwnerEntityId = optionalUuid(doc, "owner_entity_id", "document.owner_entity_id");
        boolean ownerMismatch = payloadOwnerEntityId != null && !payloadOwnerEntityId.equals(scope.entityId());
        UUID ownerEntityId = scope.entityId();

        UUID counterpartyEntityId = optionalUuid(doc, "counterparty_entity_id", "document.counterparty_entity_id");
        boolean counterpartyMissing = docType.bilateral() && counterpartyEntityId == null;

        UUID payloadLocationId = optionalUuid(doc, "location_id", "document.location_id");
        boolean locationMismatch = scope.locationId() != null
                && payloadLocationId != null
                && !payloadLocationId.equals(scope.locationId());
        UUID locationId = scope.locationId() != null ? scope.locationId() : payloadLocationId;

        UUID tillPositionId = optionalUuid(doc, "till_position_id", "document.till_position_id");
        UUID deviceId = Optional.ofNullable(optionalUuid(doc, "device_id", "document.device_id"))
                .orElse(scope.deviceId());
        UUID operatorUserId = Optional.ofNullable(optionalUuid(doc, "operator_user_id", "document.operator_user_id"))
                .orElse(scope.userId());
        UUID referenceDocumentId = optionalUuid(doc, "reference_document_id", "document.reference_document_id");

        String currency = Optional.ofNullable(text(doc, "currency")).orElse("LKR");
        if (currency.length() != 3) {
            throw invalidBundle("document.currency must be a 3-letter ISO code");
        }
        BigDecimal netAmount = optionalDecimal(doc, "net_amount", "document.net_amount");
        BigDecimal taxAmount = optionalDecimal(doc, "tax_amount", "document.tax_amount");
        BigDecimal grossAmount = optionalDecimal(doc, "gross_amount", "document.gross_amount");
        Long documentDeviceSeq = Optional.ofNullable(longValue(doc, "device_seq", "document.device_seq"))
                .orElse(command.deviceSeq() > 0 ? command.deviceSeq() : null);

        String engineVersion =
                firstNonBlank(command.engineVersion(), text(payload, "engine_version"), text(doc, "engine_version"));
        Long snapshotVersion = Optional.ofNullable(command.snapshotVersion())
                .or(() -> Optional.ofNullable(longValue(payload, "snapshot_version", "payload.snapshot_version")))
                .or(() -> Optional.ofNullable(longValue(doc, "snapshot_version", "document.snapshot_version")))
                .orElse(null);

        List<DocumentLineRecord> lines = parseLines(documentId, payload.get("lines"));
        List<DocumentStateHistoryRecord> history = parseStateHistory(
                documentId,
                payload.get("state_history"),
                issuedAt,
                issuedLocal,
                operatorUserId,
                deviceId,
                text(doc, "status"));
        String finalStatus = firstNonBlank(
                text(doc, "status"),
                history.isEmpty() ? null : history.getLast().toStatus(),
                DEFAULT_ISSUED_STATUS);

        List<DocumentLinkRecord> links = parseLinks(documentId, payload.get("links"), issuedAt, operatorUserId);
        List<DocumentBundleAttachmentRecord> attachments = parseAttachments(
                ownerEntityId, documentId, payload.get("attachments"), issuedAt, operatorUserId, deviceId);

        DocumentRecord header = new DocumentRecord(
                documentId,
                docType.code(),
                seriesId,
                docNumber,
                docNumberDisplay,
                ownerEntityId,
                counterpartyEntityId,
                locationId,
                tillPositionId,
                deviceId,
                finalStatus,
                issuedAt,
                issuedLocal,
                businessDate,
                operatorUserId,
                currency,
                netAmount,
                taxAmount,
                grossAmount,
                referenceDocumentId,
                computedHash.toLowerCase(Locale.ROOT),
                DocumentOrigin.OFFLINE,
                documentDeviceSeq,
                text(doc, "notes"));

        return new ParsedBundle(
                command.eventId(),
                command.eventType(),
                command.deviceSeq(),
                Optional.ofNullable(command.occurredAt()).orElse(issuedAt),
                Optional.ofNullable(command.occurredLocal()).orElse(issuedLocal),
                engineVersion,
                snapshotVersion,
                docType,
                header,
                lines,
                links,
                history,
                attachments,
                payload,
                locationMismatch,
                ownerMismatch,
                counterpartyMissing);
    }

    private List<DocumentLineRecord> parseLines(UUID documentId, JsonNode linesNode) {
        if (linesNode == null || !linesNode.isArray()) {
            throw invalidBundle("payload.lines must be an array");
        }
        List<DocumentLineRecord> result = new ArrayList<>(linesNode.size());
        Set<Integer> seenLineNos = new HashSet<>();
        for (int i = 0; i < linesNode.size(); i++) {
            JsonNode line = linesNode.get(i);
            if (!line.isObject()) {
                throw invalidBundle("lines[" + i + "] is not an object");
            }
            Long lineNoVal = longValue(line, "line_no", "lines[" + i + "].line_no");
            if (lineNoVal == null || lineNoVal < 1 || lineNoVal > Integer.MAX_VALUE) {
                throw invalidBundle("lines[" + i + "].line_no must be an integer >= 1");
            }
            int lineNo = lineNoVal.intValue();
            if (!seenLineNos.add(lineNo)) {
                throw invalidBundle("duplicate line_no " + lineNo);
            }
            BigDecimal qty = optionalDecimal(line, "qty", "lines[" + i + "].qty");
            if (qty == null) {
                throw invalidBundle("lines[" + i + "].qty is required");
            }
            int index = i;
            UUID lineId = Optional.ofNullable(optionalUuid(line, "line_id", "lines[" + index + "].line_id"))
                    .or(() -> Optional.ofNullable(
                            optionalUuid(line, "document_line_id", "lines[" + index + "].document_line_id")))
                    .orElseGet(Ids::next);
            result.add(new DocumentLineRecord(
                    lineId,
                    documentId,
                    lineNo,
                    optionalUuid(line, "sku_id", "lines[" + i + "].sku_id"),
                    optionalUuid(line, "batch_id", "lines[" + i + "].batch_id"),
                    text(line, "uom_code"),
                    qty,
                    optionalDecimal(line, "unit_price", "lines[" + i + "].unit_price"),
                    optionalDecimal(line, "mrp_applied", "lines[" + i + "].mrp_applied"),
                    optionalDecimal(line, "control_price_applied", "lines[" + i + "].control_price_applied"),
                    text(line, "cap_reason"),
                    optionalUuid(line, "discount_rule_id", "lines[" + i + "].discount_rule_id"),
                    optionalDecimal(line, "discount_amount", "lines[" + i + "].discount_amount"),
                    optionalDecimal(line, "tax_rate_percent", "lines[" + i + "].tax_rate_percent"),
                    optionalDecimal(line, "tax_amount", "lines[" + i + "].tax_amount"),
                    optionalDecimal(line, "line_total", "lines[" + i + "].line_total"),
                    optionalDecimal(line, "unit_cost_at_issue", "lines[" + i + "].unit_cost_at_issue"),
                    text(line, "loss_category"),
                    optionalUuid(line, "reference_line_id", "lines[" + i + "].reference_line_id")));
        }
        return List.copyOf(result);
    }

    private List<DocumentStateHistoryRecord> parseStateHistory(
            UUID documentId,
            JsonNode historyNode,
            Instant defaultAt,
            LocalDateTime defaultLocal,
            UUID defaultActor,
            UUID defaultDevice,
            String explicitDocStatus) {
        List<DocumentStateHistoryRecord> rows = new ArrayList<>();
        if (historyNode != null && !historyNode.isNull()) {
            if (!historyNode.isArray()) {
                throw invalidBundle("payload.state_history must be an array");
            }
            for (int i = 0; i < historyNode.size(); i++) {
                JsonNode row = historyNode.get(i);
                if (!row.isObject()) {
                    throw invalidBundle("state_history[" + i + "] is not an object");
                }
                String toStatus = requiredText(row, "to_status", "state_history[" + i + "].to_status");
                Instant at = Optional.ofNullable(
                                optionalInstant(row, "occurred_at", "state_history[" + i + "].occurred_at"))
                        .orElse(defaultAt);
                rows.add(new DocumentStateHistoryRecord(
                        Optional.ofNullable(optionalUuid(row, "history_id", "state_history[" + i + "].history_id"))
                                .orElseGet(Ids::next),
                        documentId,
                        text(row, "from_status"),
                        toStatus,
                        at,
                        at.atZone(businessZone).toLocalDateTime(),
                        Optional.ofNullable(
                                        optionalUuid(row, "actor_user_id", "state_history[" + i + "].actor_user_id"))
                                .orElse(defaultActor),
                        Optional.ofNullable(optionalUuid(row, "device_id", "state_history[" + i + "].device_id"))
                                .orElse(defaultDevice),
                        text(row, "reason_code"),
                        text(row, "reason_text")));
            }
        }
        if (rows.isEmpty()) {
            String toStatus = explicitDocStatus == null ? DEFAULT_ISSUED_STATUS : explicitDocStatus;
            rows.add(new DocumentStateHistoryRecord(
                    Ids.next(),
                    documentId,
                    DRAFT_STATUS,
                    toStatus,
                    defaultAt,
                    defaultLocal,
                    defaultActor,
                    defaultDevice,
                    null,
                    null));
        }
        return List.copyOf(rows);
    }

    private List<DocumentLinkRecord> parseLinks(
            UUID documentId, JsonNode linksNode, Instant defaultAt, UUID defaultActor) {
        if (linksNode == null || linksNode.isNull()) {
            return List.of();
        }
        if (!linksNode.isArray()) {
            throw invalidBundle("payload.links must be an array");
        }
        List<DocumentLinkRecord> links = new ArrayList<>(linksNode.size());
        for (int i = 0; i < linksNode.size(); i++) {
            JsonNode row = linksNode.get(i);
            if (!row.isObject()) {
                throw invalidBundle("links[" + i + "] is not an object");
            }
            UUID fromDocId = Optional.ofNullable(
                            optionalUuid(row, "from_document_id", "links[" + i + "].from_document_id"))
                    .orElse(documentId);
            UUID toDocId = requiredUuid(row, "to_document_id", "links[" + i + "].to_document_id");
            String linkTypeRaw = requiredText(row, "link_type", "links[" + i + "].link_type");
            LinkType linkType;
            try {
                linkType = LinkType.valueOf(linkTypeRaw);
            } catch (IllegalArgumentException badType) {
                throw invalidBundle("links[" + i + "].link_type is invalid: " + linkTypeRaw);
            }
            links.add(new DocumentLinkRecord(
                    fromDocId,
                    toDocId,
                    linkType,
                    optionalDecimal(row, "amount", "links[" + i + "].amount"),
                    Optional.ofNullable(optionalInstant(row, "created_at", "links[" + i + "].created_at"))
                            .orElse(defaultAt),
                    Optional.ofNullable(optionalUuid(row, "created_by", "links[" + i + "].created_by"))
                            .orElse(defaultActor)));
        }
        return List.copyOf(links);
    }

    private List<DocumentBundleAttachmentRecord> parseAttachments(
            UUID ownerEntityId,
            UUID documentId,
            JsonNode attachmentsNode,
            Instant defaultCapturedAt,
            UUID defaultActor,
            UUID defaultDevice) {
        if (attachmentsNode == null || attachmentsNode.isNull()) {
            return List.of();
        }
        if (!attachmentsNode.isArray()) {
            throw invalidBundle("payload.attachments must be an array");
        }
        List<DocumentBundleAttachmentRecord> result = new ArrayList<>(attachmentsNode.size());
        for (int i = 0; i < attachmentsNode.size(); i++) {
            JsonNode row = attachmentsNode.get(i);
            if (!row.isObject()) {
                throw invalidBundle("attachments[" + i + "] is not an object");
            }
            UUID attachmentId = requiredUuid(row, "attachment_id", "attachments[" + i + "].attachment_id");
            String key = firstNonBlank(
                    text(row, "object_key"), "attachments/" + ownerEntityId + "/" + documentId + "/" + attachmentId);
            String hash = text(row, "content_hash");
            String normalizedHash = hash == null ? null : hash.strip().toLowerCase(Locale.ROOT);
            String status = Optional.ofNullable(text(row, "status")).orElse("PENDING");
            if (!Set.of("PENDING", "COMPLETE", "FAILED").contains(status)) {
                throw invalidBundle("attachments[" + i + "].status is invalid");
            }
            Instant capturedAt = Optional.ofNullable(
                            optionalInstant(row, "captured_at", "attachments[" + i + "].captured_at"))
                    .orElse(defaultCapturedAt != null ? defaultCapturedAt : clock.instant());
            result.add(new DocumentBundleAttachmentRecord(
                    attachmentId,
                    documentId,
                    key,
                    normalizedHash,
                    text(row, "content_type"),
                    status,
                    capturedAt,
                    Optional.ofNullable(optionalUuid(row, "captured_by", "attachments[" + i + "].captured_by"))
                            .orElse(defaultActor),
                    Optional.ofNullable(optionalUuid(row, "device_id", "attachments[" + i + "].device_id"))
                            .orElse(defaultDevice),
                    optionalInstant(row, "upload_expires_at", "attachments[" + i + "].upload_expires_at")));
        }
        return List.copyOf(result);
    }

    private Optional<ExistingHeader> lockExistingHeader(UUID documentId) {
        return jdbc
                .query(
                        """
                        select document_id, content_hash, status, issued_at
                          from kernel.document
                         where document_id = ?
                           for update
                        """,
                        (rs, rowNum) -> new ExistingHeader(
                                rs.getObject("document_id", UUID.class),
                                rs.getString("content_hash"),
                                rs.getString("status"),
                                rs.getTimestamp("issued_at") == null
                                        ? null
                                        : rs.getTimestamp("issued_at").toInstant()),
                        documentId)
                .stream()
                .findFirst();
    }

    private IngestedDocumentBundle handleReplay(ParsedBundle parsed, ExistingHeader existing, ScopeContext scope) {
        boolean hashDiffers = existing.contentHash() != null
                && !existing.contentHash().equalsIgnoreCase(parsed.header().contentHash());
        if (hashDiffers) {
            audit.record(
                    AUDIT_REPLAY_DIFFERS,
                    Subject.of("document", parsed.documentId()),
                    Map.of("contentHash", existing.contentHash()),
                    Map.of(
                            "contentHash", parsed.header().contentHash(),
                            "docTypeCode", parsed.docType().code(),
                            "eventType", parsed.eventType()),
                    scope,
                    "Replayed offline document carried a different content hash");
        }
        DocumentRecord storedDoc = documents.findById(parsed.documentId()).orElse(parsed.header());
        List<DocumentLineRecord> storedLines = documents.findLines(parsed.documentId());
        List<DocumentLinkRecord> storedLinks = documents.findLinks(parsed.documentId());
        List<DocumentStateHistoryRecord> storedHistory = documents.findHistory(parsed.documentId());
        List<DocumentBundleAttachmentRecord> storedAttachments = findAttachments(parsed.documentId());
        DocumentIngestFlags flags = new DocumentIngestFlags(
                NumberingService.Outcome.ALREADY_PAST,
                null,
                false,
                false,
                null,
                parsed.locationMismatch(),
                parsed.ownerMismatch(),
                parsed.counterpartyMissing(),
                false,
                false,
                false,
                hashDiffers);
        return new IngestedDocumentBundle(
                parsed.eventId(),
                parsed.eventType(),
                parsed.deviceSeq(),
                parsed.occurredAt(),
                parsed.occurredLocal(),
                parsed.engineVersion(),
                parsed.snapshotVersion(),
                storedDoc,
                storedLines,
                storedLinks,
                storedHistory,
                storedAttachments,
                parsed.payload(),
                flags,
                true);
    }

    private NumberingCheck checkAndObserveSeries(ParsedBundle parsed, ScopeContext scope) {
        UUID seriesId = parsed.header().seriesId();
        Long docNumber = parsed.header().docNumber();
        if (seriesId == null) {
            return new NumberingCheck(false, NumberingService.Outcome.UNKNOWN, null, null, false);
        }
        Boolean exists = jdbc.queryForObject(
                "select exists (select 1 from kernel.numbering_series where series_id = ?)", Boolean.class, seriesId);
        if (!Boolean.TRUE.equals(exists)) {
            return new NumberingCheck(false, NumberingService.Outcome.UNKNOWN, null, null, false);
        }
        NumberingService.Observed observed = numbering.observeDeviceNumber(seriesId, docNumber, scope);
        UUID duplicateOf = findDuplicateDocumentId(seriesId, docNumber, parsed.documentId());
        boolean jumped = (observed.outcome() == NumberingService.Outcome.RAISED
                        || observed.outcome() == NumberingService.Outcome.ALREADY_PAST)
                && observed.nextNumberBefore() != null
                && docNumber > observed.nextNumberBefore();
        return new NumberingCheck(true, observed.outcome(), observed.nextNumberBefore(), duplicateOf, jumped);
    }

    private UUID findDuplicateDocumentId(UUID seriesId, long docNumber, UUID currentDocumentId) {
        return jdbc
                .query(
                        """
                        select document_id
                          from kernel.document
                         where series_id = ? and doc_number = ? and document_id <> ?
                         limit 1
                        """,
                        (rs, rowNum) -> rs.getObject("document_id", UUID.class),
                        seriesId,
                        docNumber,
                        currentDocumentId)
                .stream()
                .findFirst()
                .orElse(null);
    }

    private ReferenceResolution resolveReferences(ParsedBundle parsed) {
        UUID referenceDocId = parsed.header().referenceDocumentId();
        boolean referenceMissing = false;
        if (referenceDocId != null && !documentExists(referenceDocId)) {
            referenceDocId = null;
            referenceMissing = true;
        }

        List<DocumentLineRecord> resolvedLines = new ArrayList<>(parsed.lines().size());
        for (DocumentLineRecord line : parsed.lines()) {
            UUID refLineId = line.referenceLineId();
            if (refLineId != null && !lineExists(refLineId)) {
                refLineId = null;
                referenceMissing = true;
            }
            resolvedLines.add(new DocumentLineRecord(
                    line.id(),
                    line.documentId(),
                    line.lineNo(),
                    line.skuId(),
                    line.batchId(),
                    line.uomCode(),
                    line.qty(),
                    line.unitPrice(),
                    line.mrpApplied(),
                    line.controlPriceApplied(),
                    line.capReason(),
                    line.discountRuleId(),
                    line.discountAmount(),
                    line.taxRatePercent(),
                    line.taxAmount(),
                    line.lineTotal(),
                    line.unitCostAtIssue(),
                    line.lossCategory(),
                    refLineId));
        }

        boolean linkTargetMissing = false;
        List<DocumentLinkRecord> resolvedLinks = new ArrayList<>(parsed.links().size());
        for (DocumentLinkRecord link : parsed.links()) {
            if (link.fromDocumentId().equals(link.toDocumentId()) || !documentExists(link.toDocumentId())) {
                linkTargetMissing = true;
            } else {
                resolvedLinks.add(link);
            }
        }
        return new ReferenceResolution(
                referenceDocId,
                List.copyOf(resolvedLines),
                List.copyOf(resolvedLinks),
                referenceMissing,
                linkTargetMissing);
    }

    private DocumentRecord persistBundle(ParsedBundle parsed, NumberingCheck numberingCheck, ReferenceResolution refs) {
        DocumentRecord target = parsed.header();
        boolean issueHeader = numberingCheck.seriesKnown() && numberingCheck.duplicateOfDocumentId() == null;

        // V0055: insert unissued header first so document_line / document_unissued /
        // document_open_for_write allow inserting child rows before setting issued_at.
        jdbc.update(
                """
                insert into kernel.document (
                    document_id, doc_type_code, owner_entity_id, counterparty_entity_id, location_id,
                    till_position_id, device_id, status, business_date, operator_user_id, currency,
                    net_amount, tax_amount, gross_amount, reference_document_id, origin, device_seq,
                    engine_version, snapshot_version, notes
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                target.id(),
                target.docTypeCode(),
                target.ownerEntityId(),
                target.counterpartyEntityId(),
                target.locationId(),
                target.tillPositionId(),
                target.deviceId(),
                DRAFT_STATUS,
                target.businessDate(),
                target.operatorUserId(),
                target.currency(),
                target.netAmount(),
                target.taxAmount(),
                target.grossAmount(),
                refs.referenceDocumentId(),
                DocumentOrigin.OFFLINE.name(),
                target.deviceSeq(),
                parsed.engineVersion(),
                parsed.snapshotVersion(),
                target.notes());

        if (!refs.lines().isEmpty()) {
            documents.saveLines(target.id(), refs.lines());
        }

        for (DocumentStateHistoryRecord row : parsed.stateHistory()) {
            jdbc.update(
                    """
                    insert into kernel.document_state_history (
                        history_id, document_id, from_status, to_status, occurred_at, occurred_local,
                        actor_user_id, device_id, reason_code, reason_text
                    ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    row.id(),
                    target.id(),
                    row.fromStatus(),
                    row.toStatus(),
                    Timestamp.from(row.occurredAt()),
                    row.occurredLocal(),
                    row.actorUserId(),
                    row.deviceId(),
                    row.reasonCode(),
                    row.reasonText());
        }

        for (DocumentLinkRecord link : refs.links()) {
            documents.addLink(link);
        }

        for (DocumentBundleAttachmentRecord att : parsed.attachments()) {
            jdbc.update(
                    """
                    insert into kernel.document_attachment (
                        attachment_id, document_id, object_key, content_hash, content_type, status,
                        captured_at, captured_by, device_id, upload_expires_at
                    ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    att.attachmentId(),
                    att.documentId(),
                    att.objectKey(),
                    att.contentHash(),
                    att.contentType(),
                    att.status(),
                    Timestamp.from(att.capturedAt()),
                    att.capturedBy(),
                    att.deviceId(),
                    att.uploadExpiresAt() == null ? null : Timestamp.from(att.uploadExpiresAt()));
        }

        jdbc.update(
                """
                update kernel.document
                   set status = ?, series_id = ?, doc_number = ?, doc_number_display = ?,
                       issued_at = ?, issued_local = ?, business_date = ?, operator_user_id = ?,
                       device_id = ?, net_amount = ?, tax_amount = ?, gross_amount = ?,
                       content_hash = ?, notes = ?
                 where document_id = ?
                """,
                target.status(),
                issueHeader ? target.seriesId() : null,
                issueHeader ? target.docNumber() : null,
                target.docNumberDisplay(),
                issueHeader ? Timestamp.from(target.issuedAt()) : null,
                issueHeader ? target.issuedLocal() : null,
                target.businessDate(),
                target.operatorUserId(),
                target.deviceId(),
                target.netAmount(),
                target.taxAmount(),
                target.grossAmount(),
                target.contentHash(),
                target.notes(),
                target.id());

        return new DocumentRecord(
                target.id(),
                target.docTypeCode(),
                issueHeader ? target.seriesId() : null,
                issueHeader ? target.docNumber() : null,
                target.docNumberDisplay(),
                target.ownerEntityId(),
                target.counterpartyEntityId(),
                target.locationId(),
                target.tillPositionId(),
                target.deviceId(),
                target.status(),
                issueHeader ? target.issuedAt() : null,
                issueHeader ? target.issuedLocal() : null,
                target.businessDate(),
                target.operatorUserId(),
                target.currency(),
                target.netAmount(),
                target.taxAmount(),
                target.grossAmount(),
                refs.referenceDocumentId(),
                target.contentHash(),
                DocumentOrigin.OFFLINE,
                target.deviceSeq(),
                target.notes());
    }

    private void recordAudit(
            ParsedBundle parsed, DocumentRecord persisted, DocumentIngestFlags flags, ScopeContext scope) {
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("docTypeCode", persisted.docTypeCode());
        after.put("docNumberDisplay", persisted.docNumberDisplay());
        after.put("origin", DocumentOrigin.OFFLINE.name());
        after.put("status", persisted.status());
        after.put("deviceSeq", parsed.deviceSeq());
        if (parsed.snapshotVersion() != null) {
            after.put("snapshotVersion", parsed.snapshotVersion());
        }
        if (parsed.engineVersion() != null) {
            after.put("engineVersion", parsed.engineVersion());
        }
        audit.record(AUDIT_INGESTED, Subject.of("document", persisted.id()), null, after, scope);

        if (!flags.anyFlagged()) {
            return;
        }
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("docTypeCode", persisted.docTypeCode());
        detail.put("seriesOutcome", flags.seriesOutcome().name());
        if (flags.seriesMissing()) {
            detail.put("seriesMissing", true);
        }
        if (flags.locationMismatch()) {
            detail.put("locationMismatch", true);
        }
        if (flags.ownerMismatch()) {
            detail.put("ownerMismatch", true);
        }
        if (flags.counterpartyMissing()) {
            detail.put("counterpartyMissing", true);
        }
        if (flags.numberJumped()) {
            detail.put("numberJumped", true);
            detail.put("expectedNextNumber", flags.seriesNextNumberBefore());
            detail.put("actualNumber", parsed.header().docNumber());
        }
        if (flags.referenceMissing()) {
            detail.put("referenceMissing", true);
        }
        if (flags.linkTargetMissing()) {
            detail.put("linkTargetMissing", true);
        }
        if (flags.duplicateNumber()) {
            detail.put("duplicateNumber", true);
            detail.put("existingDocumentId", flags.duplicateOfDocumentId().toString());
            detail.put("docNumber", parsed.header().docNumber());
            audit.record(
                    AUDIT_NUMBER_DUPLICATED,
                    Subject.of("document", persisted.id()),
                    null,
                    detail,
                    scope,
                    "Duplicate offline document number in series");
        } else {
            audit.record(
                    AUDIT_FLAGGED,
                    Subject.of("document", persisted.id()),
                    null,
                    detail,
                    scope,
                    "Offline document bundle ingested with anomalies");
        }
    }

    private List<DocumentBundleAttachmentRecord> findAttachments(UUID documentId) {
        return jdbc.query(
                """
                select attachment_id, document_id, object_key, content_hash, content_type, status,
                       captured_at, captured_by, device_id, upload_expires_at
                  from kernel.document_attachment
                 where document_id = ?
                 order by attachment_id
                """,
                (rs, rowNum) -> new DocumentBundleAttachmentRecord(
                        rs.getObject("attachment_id", UUID.class),
                        rs.getObject("document_id", UUID.class),
                        rs.getString("object_key"),
                        rs.getString("content_hash"),
                        rs.getString("content_type"),
                        rs.getString("status"),
                        rs.getTimestamp("captured_at").toInstant(),
                        rs.getObject("captured_by", UUID.class),
                        rs.getObject("device_id", UUID.class),
                        rs.getTimestamp("upload_expires_at") == null
                                ? null
                                : rs.getTimestamp("upload_expires_at").toInstant()),
                documentId);
    }

    private boolean documentExists(UUID documentId) {
        Boolean exists = jdbc.queryForObject(
                "select exists (select 1 from kernel.document where document_id = ?)", Boolean.class, documentId);
        return Boolean.TRUE.equals(exists);
    }

    private boolean lineExists(UUID documentLineId) {
        Boolean exists = jdbc.queryForObject(
                "select exists (select 1 from kernel.document_line where document_line_id = ?)",
                Boolean.class,
                documentLineId);
        return Boolean.TRUE.equals(exists);
    }

    private static boolean isAllowedPolicyClass(PolicyClass policyClass) {
        return policyClass == PolicyClass.OWN || policyClass == PolicyClass.DEVICE;
    }

    private static ProblemException invalidBundle(String reason) {
        return new ProblemException("document.bundle.invalid", Map.of("reason", reason));
    }

    private static String requireTypeCode(DocumentPostIngestHook hook) {
        String code = hook.docTypeCode();
        if (code == null || code.isBlank()) {
            throw new IllegalStateException("DocumentPostIngestHook docTypeCode must not be blank");
        }
        return code;
    }

    private static String stripVersion(String eventType) {
        int version = eventType.lastIndexOf(".v");
        if (version > 0 && version + 2 < eventType.length()) {
            String suffix = eventType.substring(version + 2);
            if (suffix.chars().allMatch(Character::isDigit)) {
                return eventType.substring(0, version);
            }
        }
        return eventType;
    }

    private static JsonNode field(JsonNode node, String name) {
        JsonNode value = node.get(name);
        return value == null || value.isNull() ? null : value;
    }

    private static String text(JsonNode node, String name) {
        JsonNode value = field(node, name);
        return value == null ? null : value.asText();
    }

    private static String requiredText(JsonNode node, String name, String path) {
        String value = text(node, name);
        if (value == null || value.isBlank()) {
            throw invalidBundle(path + " is missing or blank");
        }
        return value;
    }

    private static String firstNonBlank(String... candidates) {
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isBlank()) {
                return candidate;
            }
        }
        return null;
    }

    private static UUID optionalUuid(JsonNode node, String name, String path) {
        String raw = text(node, name);
        if (raw == null) {
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException ex) {
            throw invalidBundle(path + " is not a valid UUID");
        }
    }

    private static UUID requiredUuid(JsonNode node, String name, String path) {
        UUID value = optionalUuid(node, name, path);
        if (value == null) {
            throw invalidBundle(path + " is required");
        }
        return value;
    }

    private static Long longValue(JsonNode node, String name, String path) {
        JsonNode value = field(node, name);
        if (value == null) {
            return null;
        }
        try {
            if (value.isIntegralNumber() || value.canConvertToExactIntegral()) {
                return value.asLong();
            }
            return Long.parseLong(value.asText());
        } catch (NumberFormatException ex) {
            throw invalidBundle(path + " is not an integer");
        }
    }

    private static BigDecimal optionalDecimal(JsonNode node, String name, String path) {
        JsonNode value = field(node, name);
        if (value == null) {
            return null;
        }
        if (!value.isTextual()) {
            throw invalidBundle(path + " must be a decimal written as text");
        }
        try {
            return new BigDecimal(value.asText());
        } catch (NumberFormatException ex) {
            throw invalidBundle(path + " is not a valid decimal");
        }
    }

    private static Instant optionalInstant(JsonNode node, String name, String path) {
        String raw = text(node, name);
        if (raw == null) {
            return null;
        }
        try {
            return Instant.parse(raw);
        } catch (DateTimeParseException ex) {
            throw invalidBundle(path + " is not a valid instant");
        }
    }

    private static Instant requiredInstant(JsonNode node, String name, String path) {
        Instant value = optionalInstant(node, name, path);
        if (value == null) {
            throw invalidBundle(path + " is required");
        }
        return value;
    }

    private static LocalDate requiredDate(JsonNode node, String name, String path) {
        String raw = text(node, name);
        if (raw == null) {
            throw invalidBundle(path + " is required");
        }
        try {
            return LocalDate.parse(raw);
        } catch (DateTimeParseException ex) {
            throw invalidBundle(path + " is not a valid ISO local date");
        }
    }

    private LocalDateTime optionalLocalDateTime(JsonNode node, String name, Instant fallback) {
        String raw = text(node, name);
        if (raw == null) {
            return fallback.atZone(businessZone).toLocalDateTime();
        }
        try {
            return LocalDateTime.parse(raw);
        } catch (DateTimeParseException ex) {
            throw invalidBundle("document." + name + " is not a valid local timestamp");
        }
    }

    private record ExistingHeader(UUID documentId, String contentHash, String status, Instant issuedAt) {}

    private record NumberingCheck(
            boolean seriesKnown,
            NumberingService.Outcome outcome,
            Long nextNumberBefore,
            UUID duplicateOfDocumentId,
            boolean numberJumped) {}

    private record ReferenceResolution(
            UUID referenceDocumentId,
            List<DocumentLineRecord> lines,
            List<DocumentLinkRecord> links,
            boolean referenceMissing,
            boolean linkTargetMissing) {}

    private record ParsedBundle(
            UUID eventId,
            String eventType,
            long deviceSeq,
            Instant occurredAt,
            LocalDateTime occurredLocal,
            String engineVersion,
            Long snapshotVersion,
            DocumentType docType,
            DocumentRecord header,
            List<DocumentLineRecord> lines,
            List<DocumentLinkRecord> links,
            List<DocumentStateHistoryRecord> stateHistory,
            List<DocumentBundleAttachmentRecord> attachments,
            JsonNode payload,
            boolean locationMismatch,
            boolean ownerMismatch,
            boolean counterpartyMissing) {

        UUID documentId() {
            return header.id();
        }
    }
}
