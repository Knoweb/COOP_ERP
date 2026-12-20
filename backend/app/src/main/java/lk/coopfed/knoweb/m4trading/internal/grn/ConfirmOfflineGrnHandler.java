package lk.coopfed.knoweb.m4trading.internal.grn;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lk.coopfed.knoweb.kernel.api.AuditFacade;
import lk.coopfed.knoweb.kernel.api.CommandHandler;
import lk.coopfed.knoweb.kernel.api.DocumentBaseRepository;
import lk.coopfed.knoweb.kernel.api.DocumentIngestFlags;
import lk.coopfed.knoweb.kernel.api.DocumentIssuance;
import lk.coopfed.knoweb.kernel.api.DocumentLineRecord;
import lk.coopfed.knoweb.kernel.api.DocumentLinks;
import lk.coopfed.knoweb.kernel.api.DocumentRecord;
import lk.coopfed.knoweb.kernel.api.EventPublisher;
import lk.coopfed.knoweb.kernel.api.Handles;
import lk.coopfed.knoweb.kernel.api.Ids;
import lk.coopfed.knoweb.kernel.api.IngestedDocumentBundle;
import lk.coopfed.knoweb.kernel.api.LinkType;
import lk.coopfed.knoweb.kernel.api.PolicyClass;
import lk.coopfed.knoweb.kernel.api.ProblemException;
import lk.coopfed.knoweb.kernel.api.Scope;
import lk.coopfed.knoweb.kernel.api.ScopeContext;
import lk.coopfed.knoweb.kernel.api.Subject;
import lk.coopfed.knoweb.m1party.query.RelationshipQueries;
import lk.coopfed.knoweb.m1party.query.RelationshipView;
import lk.coopfed.knoweb.m2catalogue.api.BatchRegistration;
import lk.coopfed.knoweb.m2catalogue.api.RegisterBatch;
import lk.coopfed.knoweb.m2catalogue.api.RegisteredBatch;
import lk.coopfed.knoweb.m2catalogue.query.BatchFilter;
import lk.coopfed.knoweb.m2catalogue.query.BatchQueries;
import lk.coopfed.knoweb.m2catalogue.query.BatchView;
import lk.coopfed.knoweb.m2catalogue.query.CatalogueQueries;
import lk.coopfed.knoweb.m2catalogue.query.SkuView;
import lk.coopfed.knoweb.m4trading.api.DiscrepancyLine;
import lk.coopfed.knoweb.m4trading.api.DiscrepancyRaised;
import lk.coopfed.knoweb.m4trading.api.GrnConfirmed;
import lk.coopfed.knoweb.m4trading.api.GrnLineConfirmed;
import lk.coopfed.knoweb.m4trading.api.JournalPostingsReady;
import lk.coopfed.knoweb.m4trading.api.Posting;
import lk.coopfed.knoweb.m4trading.internal.document.TradingClock;
import lk.coopfed.knoweb.m4trading.internal.document.TradingDocuments;
import lk.coopfed.knoweb.m4trading.internal.document.TradingGuards;
import lk.coopfed.knoweb.m4trading.internal.document.TradingSeries;
import lk.coopfed.knoweb.m4trading.internal.grn.DiscrepancyDetector.Finding;
import lk.coopfed.knoweb.m4trading.internal.grn.DiscrepancyDetector.Variance;
import lk.coopfed.knoweb.m4trading.internal.grn.GrnDrops.DropToReceive;
import lk.coopfed.knoweb.m4trading.internal.grn.GrnDrops.ExpectedItem;
import lk.coopfed.knoweb.m4trading.internal.grn.GrnReads.Grn;
import lk.coopfed.knoweb.m4trading.internal.grn.GrnReads.GrnLine;
import lk.coopfed.knoweb.m4trading.internal.posting.PostingMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Offline GRN confirmation handler invoked inside {@link GrnPostIngestHook} (24A section 7.4).
 *
 * <p>Follows AGENTS.md's non-negotiable sync rule: never reject a fact uploaded by a till for a
 * business anomaly (missing MRP/expiry, unexpected drop/SKU, duplicate drop GRN, location mismatch,
 * or unscheduled E-09 direct-drop capture). Persist the fact, flag anomalies with {@code REVIEW}
 * audit events, register batches cleanly via M2 {@link BatchRegistration#registerOffline}, detect
 * variances, post buyer accrual journals, and publish canonical {@link GrnConfirmed} ({@code
 * grn.confirmed.v1}) so M5 and M8 apply the same downstream pipeline as online GRNs.
 */
@Service
@CommandHandler(permission = "shop.grn.confirm")
public class ConfirmOfflineGrnHandler implements Handles<ConfirmOfflineGrn, Void> {

    static final String AUDIT_FLAGGED = "GRN_OFFLINE_FLAGGED";
    static final String AUDIT_E09_DEFERRED = "GRN_E09_DIRECT_DROP_DEFERRED";

    static final String FLAG_DROP_UNKNOWN = "DROP_UNKNOWN";
    static final String FLAG_ENTITY_MISMATCH = "ENTITY_MISMATCH";
    static final String FLAG_LOCATION_MISMATCH = "LOCATION_MISMATCH";
    static final String FLAG_DUPLICATE_DROP_GRN = "DUPLICATE_DROP_GRN";
    static final String FLAG_E09_DIRECT_DROP_DEFERRED = "E09_DIRECT_DROP_DEFERRED";
    static final String FLAG_UNEXPECTED_SKU = "UNEXPECTED_SKU";
    static final String FLAG_SKU_UNRESOLVED = "SKU_UNRESOLVED";
    static final String FLAG_MRP_MISSING = "MRP_MISSING";
    static final String FLAG_MRP_INVALID = "MRP_INVALID";
    static final String FLAG_EXPIRY_MISSING = "EXPIRY_MISSING";
    static final String FLAG_EXPIRY_INVALID = "EXPIRY_BEFORE_MANUFACTURE";
    static final String FLAG_BATCH_DEFERRED = "BATCH_REGISTRATION_DEFERRED";
    static final String FLAG_COST_MISSING = "COST_MISSING";
    static final String FLAG_INVALID_QUANTITIES = "INVALID_QUANTITIES";

    private final JdbcTemplate jdbc;
    private final DocumentBaseRepository documents;
    private final DocumentIssuance issuance;
    private final DocumentLinks links;
    private final TradingSeries series;
    private final GrnReads reads;
    private final GrnDrops drops;
    private final RelationshipQueries relationships;
    private final CatalogueQueries catalogue;
    private final BatchQueries batchQueries;
    private final BatchRegistration batches;
    private final PostingMapper postings;
    private final TradingClock clock;
    private final AuditFacade audit;
    private final EventPublisher events;

    ConfirmOfflineGrnHandler(
            JdbcTemplate jdbc,
            DocumentBaseRepository documents,
            DocumentIssuance issuance,
            DocumentLinks links,
            TradingSeries series,
            GrnReads reads,
            GrnDrops drops,
            RelationshipQueries relationships,
            CatalogueQueries catalogue,
            BatchQueries batchQueries,
            BatchRegistration batches,
            PostingMapper postings,
            TradingClock clock,
            AuditFacade audit,
            EventPublisher events) {
        this.jdbc = jdbc;
        this.documents = documents;
        this.issuance = issuance;
        this.links = links;
        this.series = series;
        this.reads = reads;
        this.drops = drops;
        this.relationships = relationships;
        this.catalogue = catalogue;
        this.batchQueries = batchQueries;
        this.batches = batches;
        this.postings = postings;
        this.clock = clock;
        this.audit = audit;
        this.events = events;
    }

    @Override
    @Transactional
    public Void handle(ConfirmOfflineGrn command, ScopeContext scope) {
        if (command == null || command.bundle() == null || command.bundle().document() == null) {
            throw new ProblemException("request.invalid");
        }
        if (scope == null
                || !scope.hasActiveScope()
                || scope.entityId() == null
                || (scope.policyClass() != PolicyClass.OWN && scope.policyClass() != PolicyClass.DEVICE)) {
            throw new ProblemException("scope.invalid");
        }

        IngestedDocumentBundle bundle = command.bundle();
        DocumentRecord doc = bundle.document();
        UUID grnId = doc.id();
        if (reads.grn(grnId).isPresent()) {
            return null;
        }

        UUID receiverEntityId = doc.ownerEntityId();
        UUID receiverLocationId = doc.locationId() != null ? doc.locationId() : scope.locationId();
        if (receiverLocationId == null) {
            throw new ProblemException("m4.grn.location_unknown");
        }
        ScopeContext ownScope =
                ownScope(scope, receiverEntityId, receiverLocationId, doc.operatorUserId(), doc.deviceId());

        Set<String> flags = new LinkedHashSet<>();
        collectKernelIngestFlags(bundle.flags(), flags);

        JsonNode payload = bundle.payload() == null ? null : bundle.payload();
        JsonNode grnNode = payload == null ? null : payload.path("grn");
        UUID dropId = uuid(grnNode, "drop_id", "dropId");
        UUID payloadSupplierId = uuid(grnNode, "supplier_id", "supplierId");
        UUID deliveryDocumentId =
                firstNonNull(uuid(grnNode, "delivery_document_id", "deliveryDocumentId"), doc.referenceDocumentId());
        String deliveryNoteNo = text(grnNode, "delivery_note_no", "deliveryNoteNo");
        String supplierRef = text(grnNode, "supplier_ref", "supplierRef");
        LocalDate receivedOn = Optional.ofNullable(localDate(grnNode, "received_on", "receivedOn"))
                .orElse(doc.businessDate() != null ? doc.businessDate() : clock.today());
        UUID countedBy = firstNonNull(uuid(grnNode, "counted_by", "countedBy"), doc.operatorUserId());
        UUID confirmedBy = firstNonNull(uuid(grnNode, "confirmed_by", "confirmedBy"), doc.operatorUserId());
        Instant confirmedAt = firstNonNull(
                instant(grnNode, "confirmed_at", "confirmedAt"), doc.issuedAt() != null ? doc.issuedAt() : clock.now());

        UUID sellerEntityId = null;
        UUID relationshipId = null;
        UUID dbSupplierId = null;
        DropToReceive expectedDrop = null;
        boolean e09DirectDrop = false;

        if (dropId != null) {
            // In trading.doc_grn, a drop-based GRN always leaves supplier_id NULL even when Till UI
            // populates payload.grn.supplier_id with seller_entity_id (ShopManagementScreens.kt).
            expectedDrop = tryFindDrop(dropId);
            if (expectedDrop != null) {
                sellerEntityId = expectedDrop.sellerEntityId();
                relationshipId = expectedDrop.relationshipId();
                deliveryDocumentId = expectedDrop.deliveryNoteId();
                if (!receiverEntityId.equals(expectedDrop.billToEntityId())) {
                    flags.add(FLAG_ENTITY_MISMATCH);
                }
                if (!receiverLocationId.equals(expectedDrop.shipToLocationId())) {
                    flags.add(FLAG_LOCATION_MISMATCH);
                }
                if (drops.alreadyCaptured(dropId)) {
                    flags.add(FLAG_DUPLICATE_DROP_GRN);
                }
            } else {
                flags.add(FLAG_DROP_UNKNOWN);
                sellerEntityId = firstNonNull(payloadSupplierId, doc.counterpartyEntityId());
            }
        } else {
            dbSupplierId = payloadSupplierId;
            if (deliveryNoteNo != null || supplierRef != null || dbSupplierId == null) {
                // doc 10 E-09: direct-drop / unscheduled GRN without snapshot drop; flag and defer
                // DN matching, cost allocation, stock and accounting until E-09 rules are approved.
                e09DirectDrop = true;
                flags.add(FLAG_E09_DIRECT_DROP_DEFERRED);
                if (sellerEntityId == null) {
                    sellerEntityId = doc.counterpartyEntityId();
                }
            }
        }

        Map<Integer, JsonNode> linePayloadsByNo = indexLinesByNo(payload == null ? null : payload.path("lines"));
        List<DocumentLineRecord> kernelLines = bundle.lines();
        List<GrnLine> persistedLines = new ArrayList<>(kernelLines.size());
        List<GrnLineConfirmed> confirmedLines = new ArrayList<>(kernelLines.size());
        Map<UUID, UUID> batchOfLine = new LinkedHashMap<>();
        List<PreparedLine> preparedLines = new ArrayList<>(kernelLines.size());
        for (int i = 0; i < kernelLines.size(); i++) {
            DocumentLineRecord kernelLine = kernelLines.get(i);
            JsonNode lineJson = linePayloadsByNo.getOrDefault(kernelLine.lineNo(), null);

            UUID skuId = kernelLine.skuId();
            ExpectedItem expectedItem =
                    expectedDrop != null && skuId != null ? expectedDrop.items().get(skuId) : null;
            if (expectedDrop != null && expectedItem == null) {
                flags.add(FLAG_UNEXPECTED_SKU);
            }

            BigDecimal expectedQty = decimal(lineJson, "expected_qty", "expectedQty");
            if (expectedQty == null && expectedItem != null) {
                expectedQty = expectedItem.expectedQty();
            }

            BigDecimal receivedQty = firstNonNull(decimal(lineJson, "received_qty", "receivedQty"), kernelLine.qty());
            if (receivedQty == null || receivedQty.signum() < 0) {
                flags.add(FLAG_INVALID_QUANTITIES);
                receivedQty = BigDecimal.ZERO;
            }

            BigDecimal damagedQty = firstNonNull(decimal(lineJson, "damaged_qty", "damagedQty"), BigDecimal.ZERO);
            if (damagedQty.signum() < 0) {
                flags.add(FLAG_INVALID_QUANTITIES);
                damagedQty = BigDecimal.ZERO;
            }
            if (damagedQty.compareTo(receivedQty) > 0) {
                flags.add(FLAG_INVALID_QUANTITIES);
                damagedQty = receivedQty;
            }

            String batchNo = blankToNull(text(lineJson, "batch_no", "batchNo"));
            LocalDate manufactureDate = localDate(lineJson, "manufacture_date", "manufactureDate");
            LocalDate expiryDate = localDate(lineJson, "expiry_date", "expiryDate");
            BigDecimal printedMrp = decimal(lineJson, "printed_mrp", "printedMrp");

            BigDecimal unitCost = e09DirectDrop ? null : resolveUnitCost(expectedItem, lineJson, kernelLine);
            if (!e09DirectDrop && unitCost == null && receivedQty.signum() > 0) {
                flags.add(FLAG_COST_MISSING);
                unitCost = BigDecimal.ZERO;
            }

            UUID batchId = e09DirectDrop ? null : kernelLine.batchId();
            String resolvedBatchNo = batchNo;
            if (!e09DirectDrop && receivedQty.signum() > 0) {
                Optional<SkuView> skuOpt = skuId == null ? Optional.empty() : catalogue.getSku(skuId, ownScope);
                if (skuOpt.isEmpty() || !TradingGuards.tradable(skuOpt.get())) {
                    flags.add(FLAG_SKU_UNRESOLVED);
                } else {
                    SkuView sku = skuOpt.get();
                    boolean missingRequiredMrp =
                            sku.hasPrintedMrp() && (printedMrp == null || printedMrp.signum() <= 0);
                    if (sku.hasPrintedMrp() && printedMrp == null) {
                        flags.add(FLAG_MRP_MISSING);
                    }
                    if (printedMrp != null && printedMrp.signum() <= 0) {
                        flags.add(FLAG_MRP_INVALID);
                    }
                    boolean invalidExpiry = sku.expiryTracked()
                            && (expiryDate == null
                                    || (manufactureDate != null && expiryDate.isBefore(manufactureDate)));
                    if (sku.expiryTracked() && expiryDate == null) {
                        flags.add(FLAG_EXPIRY_MISSING);
                    }
                    if (expiryDate != null && manufactureDate != null && expiryDate.isBefore(manufactureDate)) {
                        flags.add(FLAG_EXPIRY_INVALID);
                    }

                    Optional<BatchView> preExisting = findExistingBatch(skuId, batchId, batchNo, ownScope);
                    if (preExisting.isPresent()) {
                        BatchView existingBatch = preExisting.get();
                        batchId = existingBatch.batchId();
                        resolvedBatchNo = existingBatch.batchNo();
                    } else if (missingRequiredMrp || invalidExpiry) {
                        // Frozen M2 BatchRegistration.register enforces strict MRP/expiry guards inside its
                        // @Transactional method (which would mark the outer tx rollback-only if invoked).
                        // Defer new batch registration until supervisory review/reconciliation instead of
                        // rejecting the till GRN fact (AGENTS.md; CR-22A extension deferred to M2 owner).
                        flags.add(FLAG_BATCH_DEFERRED);
                    } else {
                        // Do not pass counterparty entity UUID as M2 catalogue.supplier_id; online ConfirmGrnHandler
                        // also passes null here.
                        RegisteredBatch registered = batches.register(
                                new RegisterBatch(
                                        skuId,
                                        null,
                                        batchNo,
                                        manufactureDate,
                                        expiryDate,
                                        printedMrp,
                                        grnId,
                                        doc.docNumberDisplay(),
                                        kernelLine.lineNo()),
                                ownScope);
                        batchId = registered.batchId();
                        resolvedBatchNo = registered.batchNo();
                    }
                }
            }

            if (batchId != null) {
                batchOfLine.put(kernelLine.id(), batchId);
            }
            String uomCode = kernelLine.uomCode() != null
                    ? kernelLine.uomCode()
                    : (expectedItem != null ? expectedItem.uomCode() : "EA");

            GrnLine grnLine = new GrnLine(
                    kernelLine.id(),
                    kernelLine.lineNo(),
                    skuId,
                    uomCode,
                    expectedQty,
                    receivedQty,
                    damagedQty,
                    resolvedBatchNo,
                    manufactureDate,
                    expiryDate,
                    printedMrp,
                    unitCost,
                    batchId);
            persistedLines.add(grnLine);
            preparedLines.add(new PreparedLine(grnLine));
            confirmedLines.add(new GrnLineConfirmed(
                    grnLine.lineId(),
                    grnLine.lineNo(),
                    grnLine.skuId(),
                    batchId,
                    resolvedBatchNo,
                    grnLine.expiryDate(),
                    grnLine.printedMrp(),
                    grnLine.uomCode(),
                    grnLine.expectedQty(),
                    grnLine.receivedQty(),
                    grnLine.damagedQty(),
                    grnLine.unitCost()));
        }

        List<String> recordedFlags = List.copyOf(flags);
        insertDocGrn(
                grnId,
                receiverEntityId,
                receiverLocationId,
                sellerEntityId,
                relationshipId,
                dropId,
                deliveryDocumentId,
                dbSupplierId,
                receivedOn,
                countedBy,
                confirmedBy,
                confirmedAt,
                deliveryNoteNo,
                supplierRef,
                recordedFlags);
        for (PreparedLine prepared : preparedLines) {
            GrnLine l = prepared.line();
            jdbc.update(
                    """
                    insert into trading.doc_grn_line (
                        line_id, document_id, expected_qty, received_qty, damaged_qty,
                        batch_no, manufacture_date, expiry_date, printed_mrp, unit_cost, batch_id)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    l.lineId(),
                    grnId,
                    l.expectedQty(),
                    l.receivedQty(),
                    l.damagedQty(),
                    l.batchNo(),
                    l.manufactureDate(),
                    l.expiryDate(),
                    l.printedMrp(),
                    l.unitCost(),
                    l.batchId());
        }

        Grn grnRecord = new Grn(
                doc,
                receiverEntityId,
                receiverLocationId,
                sellerEntityId,
                relationshipId,
                dropId,
                deliveryDocumentId,
                dbSupplierId,
                receivedOn,
                confirmedAt,
                List.copyOf(persistedLines));

        boolean deferDownstreamStockAndAccounting = e09DirectDrop
                || recordedFlags.contains(FLAG_BATCH_DEFERRED)
                || recordedFlags.contains(FLAG_SKU_UNRESOLVED);

        Optional<Finding> finding =
                deferDownstreamStockAndAccounting ? Optional.empty() : DiscrepancyDetector.detect(persistedLines);
        DiscrepancyRaised raised = null;
        if (finding.isPresent()) {
            raised = raiseDiscrepancy(grnRecord, finding.get(), batchOfLine, ownScope);
        }

        List<Posting> journal = deferDownstreamStockAndAccounting
                ? List.of()
                : postings.postings(
                        GrnReads.GRN, "GOODS", "BUYER", Map.of("cost", ConfirmGrnHandler.cost(persistedLines)));

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("status", GrnReads.CONFIRMED);
        after.put("docNumber", doc.docNumberDisplay());
        after.put("origin", doc.origin().name());
        after.put("batches", batchOfLine.size());
        after.put("variance", finding.isPresent());
        after.put("downstreamDeferred", deferDownstreamStockAndAccounting);
        after.put("flags", recordedFlags);
        audit.record(ConfirmGrnHandler.AUDIT_CONFIRMED, Subject.of("grn", grnId), null, after, ownScope);

        if (raised != null) {
            Map<String, Object> disc = new LinkedHashMap<>();
            disc.put("discrepancyId", raised.discrepancyId());
            disc.put("docNumber", raised.docNumberDisplay());
            disc.put("kind", raised.kind());
            disc.put("grnId", grnId);
            audit.record(
                    ConfirmGrnHandler.AUDIT_DISCREPANCY,
                    Subject.of("discrepancy", raised.discrepancyId()),
                    null,
                    disc,
                    ownScope);
        }

        if (recordedFlags.contains(FLAG_E09_DIRECT_DROP_DEFERRED)) {
            Map<String, Object> e09Meta = new LinkedHashMap<>();
            e09Meta.put("docNumber", doc.docNumberDisplay());
            e09Meta.put("deliveryNoteNo", deliveryNoteNo);
            e09Meta.put("supplierRef", supplierRef);
            e09Meta.put("flags", recordedFlags);
            audit.record(
                    AUDIT_E09_DEFERRED,
                    Subject.of("grn", grnId),
                    null,
                    e09Meta,
                    ownScope,
                    "Direct-drop offline GRN persisted without snapshot drop; reconciliation, stock, and accounting"
                            + " deferred pending E-09");
        }

        List<String> reviewFlags = recordedFlags.stream()
                .filter(f -> !FLAG_E09_DIRECT_DROP_DEFERRED.equals(f))
                .toList();
        if (!reviewFlags.isEmpty()) {
            audit.record(
                    AUDIT_FLAGGED,
                    Subject.of("grn", grnId),
                    null,
                    Map.of("flags", recordedFlags, "docNumber", doc.docNumberDisplay()),
                    ownScope,
                    "Offline GRN applied with flagged anomalies: " + String.join(", ", reviewFlags));
        }

        if (!deferDownstreamStockAndAccounting) {
            events.publish(new GrnConfirmed(
                    grnId,
                    doc.docNumberDisplay(),
                    receiverEntityId,
                    receiverLocationId,
                    sellerEntityId,
                    relationshipId,
                    dropId,
                    deliveryDocumentId,
                    dbSupplierId,
                    confirmedAt,
                    finding.isPresent(),
                    List.copyOf(confirmedLines)));
        }
        if (raised != null) {
            events.publish(raised);
        }
        if (!journal.isEmpty()) {
            events.publish(new JournalPostingsReady(
                    grnId, GrnReads.GRN, doc.docNumberDisplay(), receiverEntityId, journal, doc.businessDate(), null));
        }
        return null;
    }

    private record PreparedLine(GrnLine line) {}

    private void insertDocGrn(
            UUID grnId,
            UUID receiverEntityId,
            UUID receiverLocationId,
            UUID sellerEntityId,
            UUID relationshipId,
            UUID dropId,
            UUID deliveryDocumentId,
            UUID supplierId,
            LocalDate receivedOn,
            UUID countedBy,
            UUID confirmedBy,
            Instant confirmedAt,
            String deliveryNoteNo,
            String supplierRef,
            List<String> flags) {
        String sql =
                """
                insert into trading.doc_grn (
                    document_id, receiver_entity_id, receiver_location_id, seller_entity_id,
                    relationship_id, drop_id, delivery_document_id, supplier_id,
                    received_on, counted_by, confirmed_by, confirmed_at,
                    delivery_note_no, supplier_ref, offline_flags)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(sql);
            ps.setObject(1, grnId);
            ps.setObject(2, receiverEntityId);
            ps.setObject(3, receiverLocationId);
            ps.setObject(4, sellerEntityId);
            ps.setObject(5, relationshipId);
            ps.setObject(6, dropId);
            ps.setObject(7, deliveryDocumentId);
            ps.setObject(8, supplierId);
            ps.setDate(9, Date.valueOf(receivedOn));
            ps.setObject(10, countedBy);
            ps.setObject(11, confirmedBy);
            ps.setTimestamp(12, Timestamp.from(confirmedAt));
            ps.setString(13, deliveryNoteNo);
            ps.setString(14, supplierRef);
            ps.setArray(15, connection.createArrayOf("text", flags.toArray(new String[0])));
            return ps;
        });
    }

    private DiscrepancyRaised raiseDiscrepancy(
            Grn grn, Finding finding, Map<UUID, UUID> batchOfLine, ScopeContext scope) {
        UUID discId = Ids.next();
        List<DocumentLineRecord> kernelLines = new ArrayList<>();
        List<DiscrepancyLine> lines = new ArrayList<>();
        int lineNo = 0;
        for (Variance variance : finding.lines()) {
            GrnLine line = variance.line();
            lineNo++;
            kernelLines.add(TradingDocuments.line(
                    Ids.next(),
                    discId,
                    lineNo,
                    line.skuId(),
                    batchOfLine.get(line.lineId()),
                    line.uomCode(),
                    variance.varianceQty(),
                    line.unitCost(),
                    null,
                    null,
                    null,
                    null,
                    line.lineId()));
            lines.add(new DiscrepancyLine(
                    line.lineId(),
                    line.skuId(),
                    batchOfLine.get(line.lineId()),
                    line.uomCode(),
                    line.expectedQty(),
                    line.receivedQty(),
                    line.damagedQty(),
                    variance.varianceQty()));
        }
        int windowDays = grn.relationshipId() == null
                ? 0
                : relationships
                        .getRelationship(grn.relationshipId(), scope)
                        .map(RelationshipView::discrepancyWindowDays)
                        .orElse(0);
        Instant windowEndsAt = clock.now().plus(Duration.ofDays(windowDays));

        documents.save(TradingDocuments.draft(
                discId,
                GrnReads.DISC,
                grn.receiverEntityId(),
                grn.sellerEntityId(),
                grn.receiverLocationId(),
                scope.userId(),
                grn.header().id(),
                null));
        documents.saveLines(discId, kernelLines);
        series.ensureEntitySeries(GrnReads.DISC, scope);
        DocumentRecord issued =
                issuance.issue(documents.findByIdForUpdate(discId).orElseThrow(), documents.findLines(discId), scope);
        documents.addStateTransition(
                clock.transition(
                        discId,
                        TradingDocuments.ISSUED,
                        ConfirmGrnHandler.RAISED,
                        scope.userId(),
                        finding.kind(),
                        null),
                scope);
        links.link(discId, grn.header().id(), LinkType.DISPUTES, null, scope);
        jdbc.update(
                """
                insert into trading.doc_discrepancy (document_id, grn_document_id, delivery_document_id, kind,
                    window_ends_at)
                values (?, ?, ?, ?, ?)
                """,
                discId,
                grn.header().id(),
                grn.deliveryDocumentId(),
                finding.kind(),
                Timestamp.from(windowEndsAt));
        for (DiscrepancyLine line : lines) {
            jdbc.update(
                    """
                    insert into trading.doc_discrepancy_line (line_id, document_id, grn_line_id, expected_qty,
                        received_qty, damaged_qty, variance_qty)
                    values (?, ?, ?, ?, ?, ?, ?)
                    """,
                    Ids.next(),
                    discId,
                    line.grnLineId(),
                    line.expectedQty(),
                    line.receivedQty(),
                    line.damagedQty() == null ? BigDecimal.ZERO : line.damagedQty(),
                    line.varianceQty());
        }
        return new DiscrepancyRaised(
                discId,
                issued.docNumberDisplay(),
                grn.header().id(),
                grn.deliveryDocumentId(),
                grn.receiverEntityId(),
                grn.receiverLocationId(),
                grn.sellerEntityId(),
                finding.kind(),
                windowEndsAt,
                List.copyOf(lines));
    }

    private Optional<BatchView> findExistingBatch(UUID skuId, UUID batchId, String batchNo, ScopeContext scope) {
        if (batchId != null && batchNo == null) {
            return batchQueries.getBatch(batchId, scope);
        }
        if (batchNo != null) {
            for (BatchView candidate : batchQueries.listBatches(new BatchFilter(skuId, batchNo, null, 50), scope)) {
                if (candidate.supplierId() == null && batchNo.equals(candidate.batchNo())) {
                    return Optional.of(candidate);
                }
            }
        }
        return Optional.empty();
    }

    private DropToReceive tryFindDrop(UUID dropId) {
        try {
            return drops.drop(dropId);
        } catch (ProblemException unknown) {
            return null;
        }
    }

    private static void collectKernelIngestFlags(DocumentIngestFlags f, Set<String> flags) {
        if (f == null) {
            return;
        }
        if (f.seriesMissing()) {
            flags.add("SERIES_MISSING");
        }
        if (f.seriesOutcome() == lk.coopfed.knoweb.kernel.api.NumberingService.Outcome.FOREIGN) {
            flags.add("SERIES_FOREIGN");
        }
        if (f.duplicateNumber()) {
            flags.add("DUPLICATE_NUMBER");
        }
        if (f.counterpartyMissing()) {
            flags.add("COUNTERPARTY_MISSING");
        }
        if (f.locationMismatch()) {
            flags.add(FLAG_LOCATION_MISMATCH);
        }
        if (f.ownerMismatch()) {
            flags.add("OWNER_MISMATCH");
        }
        if (f.numberJumped()) {
            flags.add("NUMBER_JUMPED");
        }
    }

    private static BigDecimal resolveUnitCost(
            ExpectedItem expectedItem, JsonNode lineJson, DocumentLineRecord kernelLine) {
        if (expectedItem != null && expectedItem.unitPrice() != null) {
            return expectedItem.unitPrice();
        }
        BigDecimal explicit = decimal(lineJson, "unit_cost", "unitCost");
        if (explicit != null) {
            return explicit;
        }
        if (kernelLine.unitCostAtIssue() != null) {
            return kernelLine.unitCostAtIssue();
        }
        return kernelLine.unitPrice();
    }

    private static ScopeContext ownScope(
            ScopeContext source, UUID entityId, UUID locationId, UUID fallbackUserId, UUID fallbackDeviceId) {
        Scope target = new Scope(entityId, locationId);
        return new ScopeContext(
                source.userId() != null ? source.userId() : fallbackUserId,
                source.deviceId() != null ? source.deviceId() : fallbackDeviceId,
                entityId,
                source.scopes().contains(target) ? source.scopes() : List.of(target),
                target,
                PolicyClass.OWN,
                source.grantedEntities(),
                source.mfaAt(),
                source.locale(),
                source.correlationId());
    }

    private static Map<Integer, JsonNode> indexLinesByNo(JsonNode linesNode) {
        Map<Integer, JsonNode> indexed = new HashMap<>();
        if (linesNode != null && linesNode.isArray()) {
            for (int i = 0; i < linesNode.size(); i++) {
                JsonNode node = linesNode.get(i);
                if (node != null && node.isObject()) {
                    int lineNo = node.hasNonNull("line_no")
                            ? node.path("line_no").asInt(i + 1)
                            : node.path("lineNo").asInt(i + 1);
                    indexed.put(lineNo, node);
                }
            }
        }
        return indexed;
    }

    private static UUID firstNonNull(UUID a, UUID b) {
        return a != null ? a : b;
    }

    private static <T> T firstNonNull(T a, T b) {
        return a != null ? a : b;
    }

    private static UUID uuid(JsonNode node, String... keys) {
        String raw = text(node, keys);
        if (raw == null) {
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException bad) {
            return null;
        }
    }

    private static String text(JsonNode node, String... keys) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        for (String key : keys) {
            JsonNode child = node.get(key);
            if (child != null && !child.isNull()) {
                String value = child.asText();
                if (value != null && !value.isBlank()) {
                    return value.strip();
                }
            }
        }
        return null;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static BigDecimal decimal(JsonNode node, String... keys) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        for (String key : keys) {
            JsonNode child = node.get(key);
            if (child != null && !child.isNull()) {
                if (child.isNumber()) {
                    return child.decimalValue();
                }
                String raw = child.asText();
                if (raw != null && !raw.isBlank()) {
                    try {
                        return new BigDecimal(raw.strip());
                    } catch (NumberFormatException ignored) {
                        return null;
                    }
                }
            }
        }
        return null;
    }

    private static LocalDate localDate(JsonNode node, String... keys) {
        String raw = text(node, keys);
        if (raw == null) {
            return null;
        }
        try {
            return LocalDate.parse(raw);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static Instant instant(JsonNode node, String... keys) {
        String raw = text(node, keys);
        if (raw == null) {
            return null;
        }
        try {
            return Instant.parse(raw);
        } catch (RuntimeException ignored) {
            return null;
        }
    }
}
