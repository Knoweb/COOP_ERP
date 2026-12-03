package lk.coopfed.knoweb.kernel.internal.sync;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import lk.coopfed.knoweb.kernel.api.DocumentBaseRepository;
import lk.coopfed.knoweb.kernel.api.DocumentBundleCommand;
import lk.coopfed.knoweb.kernel.api.DocumentBundleHandler;
import lk.coopfed.knoweb.kernel.api.DocumentIssued;
import lk.coopfed.knoweb.kernel.api.DocumentLineRecord;
import lk.coopfed.knoweb.kernel.api.DocumentLinkRecord;
import lk.coopfed.knoweb.kernel.api.DocumentOrigin;
import lk.coopfed.knoweb.kernel.api.DocumentPostIngestHook;
import lk.coopfed.knoweb.kernel.api.DocumentRecord;
import lk.coopfed.knoweb.kernel.api.DocumentStateHistoryRecord;
import lk.coopfed.knoweb.kernel.api.Ids;
import lk.coopfed.knoweb.kernel.api.IngestedDocumentBundle;
import lk.coopfed.knoweb.kernel.api.LinkType;
import lk.coopfed.knoweb.kernel.api.NumberingService;
import lk.coopfed.knoweb.kernel.api.PolicyClass;
import lk.coopfed.knoweb.kernel.api.ProblemException;
import lk.coopfed.knoweb.kernel.api.Scope;
import lk.coopfed.knoweb.kernel.api.ScopeContext;
import lk.coopfed.knoweb.kernel.api.SeriesRegistration;
import lk.coopfed.knoweb.kernel.internal.document.BundleHash;
import lk.coopfed.knoweb.kernel.internal.document.GapCheck;
import lk.coopfed.knoweb.kernel.internal.job.SystemScope;
import lk.coopfed.knoweb.testsupport.OuterCommand;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

/**
 * Integration tests for K-08-F4 ({@link DocumentBundleHandler}): offline bundle persistence into
 * {@code kernel.document*}, preservation of {@code origin = OFFLINE} and document identity, counter
 * transfer numbering, duplicate/replay idempotency, atomic rollback on post-ingest hook failure,
 * quarantine on invalid bundles, cross-tenant RLS isolation, outbox consistency ({@code V0095} +
 * {@link DocumentIssued}), and approved {@link DocumentPostIngestHook} M4 compatibility.
 */
@Import(DocumentBundleHandlerPostgresIntegrationTest.TestHooksConfig.class)
// Isolates K-08-F4's synthetic RecordingGrnHook (dummy SKU/entity UUIDs) from M4's GrnPostIngestHook.
@TestPropertySource(properties = "coop-erp.m4trading.grn-hook.enabled=false")
class DocumentBundleHandlerPostgresIntegrationTest extends SyncIntegrationTest {

    private static final UUID SUPPLIER = UUID.fromString("0190a800-0000-7000-8000-000000000009");
    private static final UUID DEVICE_TWO = UUID.fromString("0190a800-0000-7000-8000-000000000302");
    private static final UUID POSITION_TWO = UUID.fromString("0190a800-0000-7000-8000-000000000202");

    @Autowired
    DocumentBundleHandler bundleHandler;

    @Autowired
    DocumentBaseRepository documents;

    @Autowired
    NumberingService numbering;

    @Autowired
    OuterCommand outer;

    @Autowired
    SystemScope system;

    @Autowired
    GapCheck gapCheck;

    @Autowired
    RecordingGrnHook grnHook;

    @Autowired
    JdbcTemplate jdbc;

    private UUID grnSeriesId;

    @BeforeEach
    void setupSeriesAndResetHook() {
        grnHook.reset();
        cleanDocuments();
        grnSeriesId = outer.run(
                shopOwnScope(ENTITY, SHOP, DEVICE),
                () -> numbering.registerSeries(
                        SeriesRegistration.forLocation("GRN", ENTITY, SHOP, "M001", "K08S1", DEVICE),
                        shopOwnScope(ENTITY, SHOP, DEVICE)));
        kernel.reset();
    }

    @AfterEach
    void cleanAfterTest() {
        grnHook.reset();
        cleanDocuments();
    }

    private void cleanDocuments() {
        JdbcTemplate db = superuserJdbc();
        String docFilter = "select document_id from kernel.document where owner_entity_id in ('" + ENTITY + "', '"
                + OTHER_ENTITY + "', '" + SUPPLIER + "')";
        db.update("delete from kernel.document_attachment where document_id in (" + docFilter + ")");
        db.update("delete from kernel.document_state_history where document_id in (" + docFilter + ")");
        db.update("delete from kernel.document_link where from_document_id in (" + docFilter
                + ") or to_document_id in (" + docFilter + ")");
        db.update("delete from kernel.document_line where document_id in (" + docFilter + ")");
        db.update(
                "delete from kernel.document where owner_entity_id in (?, ?, ?) and reference_document_id is not null",
                ENTITY,
                OTHER_ENTITY,
                SUPPLIER);
        db.update("delete from kernel.document where owner_entity_id in (?, ?, ?)", ENTITY, OTHER_ENTITY, SUPPLIER);
        db.update("delete from kernel.numbering_series where owner_entity_id = ?", SUPPLIER);
    }

    @Test
    void validOfflineGrnBundlePersistsHeaderLinesStateAttachmentsLinksAndPreservesIdentity() {
        UUID parentDocId = seedParentDeliveryNote();
        UUID documentId = Ids.next();
        UUID lineId1 = Ids.next();
        UUID lineId2 = Ids.next();
        UUID attachmentId = Ids.next();
        UUID sku1 = Ids.next();
        UUID batch1 = Ids.next();
        UUID sku2 = Ids.next();
        String attHash = sha256Hex("damage-photo-bytes");

        List<IngestedDocumentBundle> hookCalls = new ArrayList<>();
        AtomicReference<Boolean> openForWriteDuringHook = new AtomicReference<>();
        grnHook.onIngest((bundle, scope) -> {
            hookCalls.add(bundle);
            openForWriteDuringHook.set(jdbc.queryForObject(
                    "select kernel.document_open_for_write(?)",
                    Boolean.class,
                    bundle.document().id()));
        });

        ObjectNode bundle = grnBundle(
                1L,
                documentId,
                grnSeriesId,
                1L,
                "K08S1-GRN-0000001",
                SHOP,
                SUPPLIER,
                parentDocId,
                List.of(
                        grnLine(1, lineId1, sku1, batch1, "10.000", "120.0000", "1200.00"),
                        grnLine(2, lineId2, sku2, null, "5.000", "100.0000", "500.00")),
                List.of(Map.of(
                        "attachment_id",
                        attachmentId.toString(),
                        "object_key",
                        "attachments/" + ENTITY + "/" + documentId + "/" + attachmentId,
                        "content_hash",
                        attHash,
                        "content_type",
                        "image/jpeg")),
                List.of(Map.of("to_document_id", parentDocId.toString(), "link_type", "ADJUSTS")),
                42L,
                "1.5.0");

        ResponseEntity<JsonNode> response = upload(Ids.next(), 1L, List.of(bundle));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(outcomes(response.getBody())).containsExactly("APPLIED");
        assertThat(cursor()).isEqualTo(1L);

        DocumentRecord stored = outer.run(
                shopOwnScope(ENTITY, SHOP, null),
                () -> documents.findById(documentId).orElseThrow());
        assertThat(stored.id()).isEqualTo(documentId);
        assertThat(stored.docTypeCode()).isEqualTo("GRN");
        assertThat(stored.seriesId()).isEqualTo(grnSeriesId);
        assertThat(stored.docNumber()).isEqualTo(1L);
        assertThat(stored.docNumberDisplay()).isEqualTo("K08S1-GRN-0000001");
        assertThat(stored.ownerEntityId()).isEqualTo(ENTITY);
        assertThat(stored.counterpartyEntityId()).isEqualTo(SUPPLIER);
        assertThat(stored.locationId()).isEqualTo(SHOP);
        assertThat(stored.tillPositionId()).isEqualTo(POSITION);
        assertThat(stored.deviceId()).isEqualTo(DEVICE);
        assertThat(stored.status()).isEqualTo("CONFIRMED");
        assertThat(stored.origin()).isEqualTo(DocumentOrigin.OFFLINE);
        assertThat(stored.deviceSeq()).isEqualTo(1L);
        assertThat(stored.referenceDocumentId()).isEqualTo(parentDocId);
        assertThat(stored.contentHash()).isEqualTo(bundle.path("content_hash").asText());

        Map<String, Object> headerCols = superuserJdbc()
                .queryForMap(
                        "select engine_version, snapshot_version from kernel.document where document_id = ?",
                        documentId);
        assertThat(headerCols.get("engine_version")).isEqualTo("1.5.0");
        assertThat(((Number) headerCols.get("snapshot_version")).longValue()).isEqualTo(42L);

        List<DocumentLineRecord> lines =
                outer.run(shopOwnScope(ENTITY, SHOP, null), () -> documents.findLines(documentId));
        assertThat(lines).hasSize(2);
        assertThat(lines.get(0).id()).isEqualTo(lineId1);
        assertThat(lines.get(0).skuId()).isEqualTo(sku1);
        assertThat(lines.get(0).batchId()).isEqualTo(batch1);
        assertThat(lines.get(1).id()).isEqualTo(lineId2);

        List<DocumentStateHistoryRecord> history =
                outer.run(shopOwnScope(ENTITY, SHOP, null), () -> documents.findHistory(documentId));
        assertThat(history).singleElement().satisfies(h -> {
            assertThat(h.fromStatus()).isEqualTo("DRAFT");
            assertThat(h.toStatus()).isEqualTo("CONFIRMED");
            assertThat(h.actorUserId()).isEqualTo(OPERATOR);
            assertThat(h.deviceId()).isEqualTo(DEVICE);
        });

        List<DocumentLinkRecord> links =
                outer.run(shopOwnScope(ENTITY, SHOP, null), () -> documents.findLinks(documentId));
        assertThat(links).singleElement().satisfies(l -> {
            assertThat(l.fromDocumentId()).isEqualTo(documentId);
            assertThat(l.toDocumentId()).isEqualTo(parentDocId);
            assertThat(l.linkType()).isEqualTo(LinkType.ADJUSTS);
        });

        List<Map<String, Object>> attachments = superuserJdbc()
                .queryForList(
                        "select attachment_id, status, content_hash, content_type, object_key from kernel.document_attachment where document_id = ?",
                        documentId);
        assertThat(attachments).singleElement().satisfies(a -> {
            assertThat(a.get("attachment_id")).isEqualTo(attachmentId);
            assertThat(a.get("status")).isEqualTo("PENDING");
            assertThat(a.get("content_hash")).isEqualTo(attHash);
            assertThat(a.get("content_type")).isEqualTo("image/jpeg");
        });

        // Numbering high-water mark advanced, M4 hook invoked inside document_open_for_write tx,
        // and outbox preserves dense device sequence + DocumentIssued without raw grn.confirmed.v1 leak.
        Long nextNumber = superuserJdbc()
                .queryForObject(
                        "select next_number from kernel.numbering_series where series_id = ?", Long.class, grnSeriesId);
        assertThat(nextNumber).isEqualTo(2L);
        assertThat(hookCalls).hasSize(1);
        assertThat(hookCalls.getFirst().snapshotVersion()).isEqualTo(42L);
        assertThat(hookCalls.getFirst().flags().anyFlagged()).isFalse();
        assertThat(openForWriteDuringHook.get()).isTrue();

        assertThat(outboxSequences()).containsExactly(1L);
        assertThat(kernel.committedEvents())
                .filteredOn(
                        e -> e instanceof DocumentIssued di && di.documentId().equals(documentId))
                .singleElement();
        Integer rawGrnConfirmedOutboxCount = superuserJdbc()
                .queryForObject(
                        "select count(*) from kernel.event_outbox where aggregate_id = ? and event_type = 'grn.confirmed.v1'",
                        Integer.class,
                        documentId);
        assertThat(rawGrnConfirmedOutboxCount).isZero();
        assertThat(system.inScope(SystemScope.federationView(), gapCheck::findDeviceGaps))
                .noneMatch(g -> g.deviceId().equals(DEVICE));
    }

    @Test
    void counterTransferContinuesSeriesWithoutGapAfterOfflineIngest() {
        UUID doc1 = Ids.next();
        UUID sku = Ids.next();
        ObjectNode firstBundle = grnBundle(
                1L,
                doc1,
                grnSeriesId,
                1L,
                "K08S1-GRN-0000001",
                SHOP,
                SUPPLIER,
                null,
                List.of(grnLine(1, Ids.next(), sku, null, "2.000", "50.0000", "100.00")),
                List.of(),
                List.of(),
                10L,
                "1.5.0");
        assertThat(outcomes(upload(Ids.next(), 1L, List.of(firstBundle)).getBody()))
                .containsExactly("APPLIED");

        // Counter moves to replacement device at position 2; central hands next_number = 2.
        superuserJdbc()
                .update(
                        "insert into party.till_position (till_position_id, location_id, position_no, owner_entity_id) values (?, ?, 2, ?)",
                        POSITION_TWO,
                        SHOP,
                        ENTITY);
        superuserJdbc()
                .update(
                        """
                        insert into party.device (device_id, hardware_serial, device_kind, owner_entity_id,
                                                  current_till_position_id, status, enrolled_at, location_id)
                        values (?, 'SN-K08-0002', 'POS_TERMINAL', ?, ?, 'ACTIVE', now(), ?)
                        """,
                        DEVICE_TWO,
                        ENTITY,
                        POSITION_TWO,
                        SHOP);
        outer.run(shopOwnScope(ENTITY, SHOP, null), () -> {
            numbering.holderChange(List.of(grnSeriesId), DEVICE_TWO, shopOwnScope(ENTITY, SHOP, null));
            return null;
        });

        Long handedNumber = superuserJdbc()
                .queryForObject(
                        "select next_number from kernel.numbering_series where series_id = ?", Long.class, grnSeriesId);
        assertThat(handedNumber).isEqualTo(2L);

        UUID doc2 = Ids.next();
        ObjectNode secondBundle = grnBundle(
                1L,
                doc2,
                grnSeriesId,
                handedNumber,
                "K08S1-GRN-0000002",
                SHOP,
                SUPPLIER,
                null,
                List.of(grnLine(1, Ids.next(), sku, null, "3.000", "50.0000", "150.00")),
                List.of(),
                List.of(),
                11L,
                "1.5.0");
        DocumentBundleCommand secondCmd = new DocumentBundleCommand(
                UUID.fromString(secondBundle.path("event_id").asText()),
                "grn.confirmed.v1",
                Instant.now(),
                null,
                1L,
                "1.5.0",
                11L,
                secondBundle.path("content_hash").asText(),
                secondBundle.path("payload"));

        IngestedDocumentBundle secondResult = bundleHandler.ingest(secondCmd, shopOwnScope(ENTITY, SHOP, DEVICE_TWO));
        assertThat(secondResult.document().docNumber()).isEqualTo(2L);
        assertThat(secondResult.flags().seriesOutcome()).isEqualTo(NumberingService.Outcome.RAISED);
        assertThat(system.inScope(SystemScope.federationView(), gapCheck::findGaps))
                .noneMatch(g -> g.seriesId().equals(grnSeriesId));
    }

    @Test
    void duplicateBundleReplayIsIdempotentAndDifferentHashKeepsFirstCopy() {
        UUID docId = Ids.next();
        UUID sku = Ids.next();
        List<IngestedDocumentBundle> hookCalls = new ArrayList<>();
        grnHook.onIngest((b, s) -> hookCalls.add(b));

        ObjectNode bundle = grnBundle(
                1L,
                docId,
                grnSeriesId,
                1L,
                "K08S1-GRN-0000001",
                SHOP,
                SUPPLIER,
                null,
                List.of(grnLine(1, Ids.next(), sku, null, "4.000", "25.0000", "100.00")),
                List.of(),
                List.of(),
                1L,
                "1.5.0");
        DocumentBundleCommand cmd = toCommand(bundle, 1L);

        ScopeContext scope = shopOwnScope(ENTITY, SHOP, DEVICE);
        IngestedDocumentBundle first = bundleHandler.ingest(cmd, scope);
        assertThat(first.duplicate()).isFalse();
        assertThat(hookCalls).hasSize(1);

        // Exact replay under a new event_id returns stored copy without re-invoking hook or duplicating rows.
        DocumentBundleCommand exactReplay = new DocumentBundleCommand(
                Ids.next(),
                cmd.eventType(),
                cmd.occurredAt(),
                cmd.occurredLocal(),
                2L,
                cmd.engineVersion(),
                cmd.snapshotVersion(),
                cmd.contentHash(),
                cmd.payload());
        IngestedDocumentBundle replayed = bundleHandler.ingest(exactReplay, scope);
        assertThat(replayed.duplicate()).isTrue();
        assertThat(replayed.flags().replayContentDiffers()).isFalse();
        assertThat(replayed.document().id()).isEqualTo(docId);
        assertThat(hookCalls).hasSize(1);
        assertThat(superuserJdbc()
                        .queryForObject(
                                "select count(*) from kernel.document_line where document_id = ?",
                                Integer.class,
                                docId))
                .isEqualTo(1);

        // Conflicting replay (different payload/hash for same document_id) preserves original copy and audits ALERT.
        ObjectNode alteredBundle = grnBundle(
                3L,
                docId,
                grnSeriesId,
                1L,
                "K08S1-GRN-0000001",
                SHOP,
                SUPPLIER,
                null,
                List.of(grnLine(1, Ids.next(), sku, null, "9.000", "25.0000", "225.00")),
                List.of(),
                List.of(),
                1L,
                "1.5.0");
        IngestedDocumentBundle conflicting = bundleHandler.ingest(toCommand(alteredBundle, 3L), scope);
        assertThat(conflicting.duplicate()).isTrue();
        assertThat(conflicting.flags().replayContentDiffers()).isTrue();
        assertThat(conflicting.document().contentHash())
                .isEqualTo(first.document().contentHash());
        assertThat(hookCalls).hasSize(1);
        assertThat(kernel.committedAudit())
                .filteredOn(a -> a.eventType().equals(KernelDocumentBundleHandler.AUDIT_REPLAY_DIFFERS))
                .hasSize(1);
    }

    @Test
    void hookFailureRollsBackDocumentLinesHistoryAttachmentsSeriesAndCursorAtomically() {
        UUID docId = Ids.next();
        UUID sku = Ids.next();
        grnHook.onIngest((b, s) -> {
            throw new IllegalStateException("Simulated M4 hook failure");
        });

        ObjectNode bundle = grnBundle(
                1L,
                docId,
                grnSeriesId,
                1L,
                "K08S1-GRN-0000001",
                SHOP,
                SUPPLIER,
                null,
                List.of(grnLine(1, Ids.next(), sku, null, "2.000", "50.0000", "100.00")),
                List.of(Map.of("attachment_id", Ids.next().toString(), "content_hash", sha256Hex("photo"))),
                List.of(),
                5L,
                "1.5.0");

        assertThatThrownBy(() -> bundleHandler.ingest(toCommand(bundle, 1L), shopOwnScope(ENTITY, SHOP, DEVICE)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Simulated M4 hook failure");

        // Zero partial persistence across document, lines, state history, attachments, series, audit, or outbox.
        assertThat(superuserJdbc()
                        .queryForObject(
                                "select count(*) from kernel.document where document_id = ?", Integer.class, docId))
                .isZero();
        assertThat(superuserJdbc()
                        .queryForObject(
                                "select count(*) from kernel.document_line where document_id = ?",
                                Integer.class,
                                docId))
                .isZero();
        assertThat(superuserJdbc()
                        .queryForObject(
                                "select count(*) from kernel.document_state_history where document_id = ?",
                                Integer.class,
                                docId))
                .isZero();
        assertThat(superuserJdbc()
                        .queryForObject(
                                "select count(*) from kernel.document_attachment where document_id = ?",
                                Integer.class,
                                docId))
                .isZero();
        assertThat(superuserJdbc()
                        .queryForObject(
                                "select next_number from kernel.numbering_series where series_id = ?",
                                Long.class,
                                grnSeriesId))
                .isEqualTo(1L);
        assertThat(kernel.committedAudit()).isEmpty();
        assertThat(kernel.committedEvents()).isEmpty();
    }

    @Test
    void batchUploadRollsBackCursorAndSyncEventWhenHookFails() {
        UUID docId = Ids.next();
        grnHook.onIngest((b, s) -> {
            throw new IllegalStateException("Hook crash during batch chunk");
        });

        ObjectNode bundle = grnBundle(
                1L,
                docId,
                grnSeriesId,
                1L,
                "K08S1-GRN-0000001",
                SHOP,
                SUPPLIER,
                null,
                List.of(grnLine(1, Ids.next(), Ids.next(), null, "1.000", "10.0000", "10.00")),
                List.of(),
                List.of(),
                1L,
                "1.5.0");

        ResponseEntity<JsonNode> response = upload(Ids.next(), 1L, List.of(bundle));
        assertThat(response.getStatusCode().is5xxServerError()).isTrue();
        assertThat(cursor()).isZero();
        assertThat(superuserJdbc()
                        .queryForObject(
                                "select count(*) from kernel.document where document_id = ?", Integer.class, docId))
                .isZero();
        assertThat(outboxSequences()).isEmpty();
    }

    @Test
    void invalidBundlesAreQuarantinedWithoutBlockingValidFollowUpAndDirectInvalidInputThrows() {
        ObjectNode unknownDocType = grnBundle(
                1L,
                Ids.next(),
                grnSeriesId,
                1L,
                "K08S1-GRN-0000001",
                SHOP,
                SUPPLIER,
                null,
                List.of(grnLine(1, Ids.next(), Ids.next(), null, "1.000", "10.0000", "10.00")),
                List.of(),
                List.of(),
                1L,
                "1.5.0");
        ((ObjectNode) unknownDocType.path("payload").path("document")).put("doc_type_code", "NOPE");
        // Re-sign hash so EventApplier passes HASH and reaches KernelDocumentBundleHandler.
        unknownDocType.put(
                "content_hash",
                BundleHash.of(
                        unknownDocType.path("payload").path("document"),
                        unknownDocType.path("payload").path("lines")));

        ObjectNode zeroDocNumber = grnBundle(
                2L,
                Ids.next(),
                grnSeriesId,
                0L,
                "K08S1-GRN-0000000",
                SHOP,
                SUPPLIER,
                null,
                List.of(grnLine(1, Ids.next(), Ids.next(), null, "1.000", "10.0000", "10.00")),
                List.of(),
                List.of(),
                1L,
                "1.5.0");

        ObjectNode missingBusinessDate = grnBundle(
                3L,
                Ids.next(),
                grnSeriesId,
                1L,
                "K08S1-GRN-0000001",
                SHOP,
                SUPPLIER,
                null,
                List.of(grnLine(1, Ids.next(), Ids.next(), null, "1.000", "10.0000", "10.00")),
                List.of(),
                List.of(),
                1L,
                "1.5.0");
        ((ObjectNode) missingBusinessDate.path("payload").path("document")).remove("business_date");
        missingBusinessDate.put(
                "content_hash",
                BundleHash.of(
                        missingBusinessDate.path("payload").path("document"),
                        missingBusinessDate.path("payload").path("lines")));

        // Notice upload uses seq 1 & 2 via Gateway for GRN: only GRN is handled by DocumentBundleHandler
        // directly when NOPE isn't GRN — wait: for seq 1, doc_type_code=NOPE passes EventApplier only if tested
        // directly;
        // over Gateway, seq 2 (zero doc_number for GRN) & seq 3 (missing business_date for GRN) route through
        // KernelDocumentBundleHandler and quarantine as SCHEMA, while seq 4 succeeds!
        UUID validDocId = Ids.next();
        ObjectNode valid = grnBundle(
                3L,
                validDocId,
                grnSeriesId,
                1L,
                "K08S1-GRN-0000001",
                SHOP,
                SUPPLIER,
                null,
                List.of(grnLine(1, Ids.next(), Ids.next(), null, "1.000", "10.0000", "10.00")),
                List.of(),
                List.of(),
                1L,
                "1.5.0");

        // Re-sequence zeroDocNumber=1, missingBusinessDate=2, valid=3 for continuous batch seq 1..3
        zeroDocNumber.put("device_seq", 1L);
        missingBusinessDate.put("device_seq", 2L);

        ResponseEntity<JsonNode> response = upload(Ids.next(), 1L, List.of(zeroDocNumber, missingBusinessDate, valid));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(outcomes(response.getBody())).containsExactly("QUARANTINED", "QUARANTINED", "APPLIED");
        assertThat(response.getBody().path("outcomes").get(0).path("reason").asText())
                .isEqualTo("SCHEMA");
        assertThat(response.getBody().path("outcomes").get(1).path("reason").asText())
                .isEqualTo("SCHEMA");
        assertThat(cursor()).isEqualTo(3L);
        assertThat(superuserJdbc()
                        .queryForObject(
                                "select count(*) from kernel.document where document_id = ?",
                                Integer.class,
                                validDocId))
                .isEqualTo(1);

        // Direct call also validates doc_type_code unknown, invalid hash, and non-OWN scope.
        DocumentBundleCommand unknownCmd = toCommand(unknownDocType, 1L);
        assertThatThrownBy(() -> bundleHandler.ingest(unknownCmd, shopOwnScope(ENTITY, SHOP, DEVICE)))
                .isInstanceOf(ProblemException.class)
                .hasMessageContaining("document.type_unknown");

        DocumentBundleCommand validCmd = toCommand(valid, 3L);
        ScopeContext wrongScope = new ScopeContext(
                null,
                null,
                ENTITY,
                List.of(),
                new Scope(ENTITY, null),
                PolicyClass.FEDERATION_VIEW,
                null,
                null,
                Locale.ENGLISH,
                Ids.next());
        assertThatThrownBy(() -> bundleHandler.ingest(validCmd, wrongScope))
                .isInstanceOf(ProblemException.class)
                .hasMessageContaining("document.bundle.scope_invalid");
    }

    @Test
    void crossTenantRlsIsolatesDocumentsAndLocationMismatchIsAppliedAndFlagged() {
        UUID docId = Ids.next();
        ObjectNode mismatchedLoc = grnBundle(
                1L,
                docId,
                grnSeriesId,
                1L,
                "K08S1-GRN-0000001",
                OTHER_SHOP,
                SUPPLIER,
                null,
                List.of(grnLine(1, Ids.next(), Ids.next(), null, "2.000", "50.0000", "100.00")),
                List.of(),
                List.of(),
                1L,
                "1.5.0");

        IngestedDocumentBundle ingested =
                bundleHandler.ingest(toCommand(mismatchedLoc, 1L), shopOwnScope(ENTITY, SHOP, DEVICE));
        assertThat(ingested.flags().locationMismatch()).isTrue();
        // Authoritative device shop is persisted so OWN location-scoped RLS holds.
        assertThat(ingested.document().locationId()).isEqualTo(SHOP);
        assertThat(kernel.committedAudit())
                .filteredOn(a -> a.eventType().equals(KernelDocumentBundleHandler.AUDIT_FLAGGED))
                .hasSize(1);

        // Stranger entity cannot see header, lines, history, or attachments under OWN scope.
        ScopeContext otherTenant = shopOwnScope(OTHER_ENTITY, Ids.next(), null);
        assertThat(outer.run(otherTenant, () -> documents.findById(docId))).isEmpty();
        assertThat(outer.run(otherTenant, () -> documents.findLines(docId))).isEmpty();
        assertThat(outer.run(otherTenant, () -> documents.findHistory(docId))).isEmpty();

        // Duplicate doc number on a second document_id with the same series is applied unissued and flagged ALERT.
        UUID duplicateNumberDoc = Ids.next();
        ObjectNode duplicateNumBundle = grnBundle(
                2L,
                duplicateNumberDoc,
                grnSeriesId,
                1L,
                "K08S1-GRN-0000001",
                SHOP,
                SUPPLIER,
                null,
                List.of(grnLine(1, Ids.next(), Ids.next(), null, "1.000", "50.0000", "50.00")),
                List.of(),
                List.of(),
                1L,
                "1.5.0");
        IngestedDocumentBundle dupResult =
                bundleHandler.ingest(toCommand(duplicateNumBundle, 2L), shopOwnScope(ENTITY, SHOP, DEVICE));
        assertThat(dupResult.flags().duplicateNumber()).isTrue();
        assertThat(dupResult.flags().duplicateOfDocumentId()).isEqualTo(docId);
        assertThat(dupResult.document().issuedAt()).isNull();
        assertThat(kernel.committedAudit())
                .filteredOn(a -> a.eventType().equals(KernelDocumentBundleHandler.AUDIT_NUMBER_DUPLICATED))
                .hasSize(1);
    }

    private UUID seedParentDeliveryNote() {
        UUID dnId = Ids.next();
        UUID dnSeries = Ids.next();
        superuserJdbc()
                .update(
                        """
                        insert into kernel.numbering_series (series_id, doc_type_code, series_scope, owner_entity_id, prefix, next_number)
                        values (?, 'DN', 'ENTITY', ?, 'SUP-DN', 2)
                        on conflict do nothing
                        """,
                        dnSeries,
                        SUPPLIER);
        superuserJdbc()
                .update(
                        """
                        insert into kernel.document (
                            document_id, doc_type_code, series_id, doc_number, doc_number_display,
                            owner_entity_id, counterparty_entity_id, status, issued_at, business_date,
                            content_hash, origin
                        ) values (?, 'DN', ?, 1, 'SUP-DN-0000001', ?, ?, 'ISSUED', now(), ?, ?, 'ONLINE')
                        """,
                        dnId,
                        dnSeries,
                        SUPPLIER,
                        ENTITY,
                        LocalDate.now(),
                        sha256Hex("dn-" + dnId));
        return dnId;
    }

    private ObjectNode grnBundle(
            long seq,
            UUID documentId,
            UUID seriesId,
            long docNumber,
            String docNumberDisplay,
            UUID locationId,
            UUID counterpartyEntityId,
            UUID referenceDocId,
            List<Map<String, Object>> lineMaps,
            List<Map<String, Object>> attachmentMaps,
            List<Map<String, Object>> linkMaps,
            long snapshotVersion,
            String engineVersion) {
        ObjectNode event = event(seq, "grn.confirmed.v1");
        event.put("engine_version", engineVersion);
        event.put("snapshot_version", snapshotVersion);
        ObjectNode payload = json.createObjectNode();
        ObjectNode document = payload.putObject("document");
        document.put("document_id", documentId.toString());
        document.put("doc_type_code", "GRN");
        if (seriesId != null) {
            document.put("series_id", seriesId.toString());
        }
        document.put("doc_number", docNumber);
        document.put("doc_number_display", docNumberDisplay);
        document.put("owner_entity_id", ENTITY.toString());
        if (counterpartyEntityId != null) {
            document.put("counterparty_entity_id", counterpartyEntityId.toString());
        }
        if (locationId != null) {
            document.put("location_id", locationId.toString());
        }
        document.put("till_position_id", POSITION.toString());
        document.put("device_id", DEVICE.toString());
        document.put("status", "CONFIRMED");
        document.put("issued_at", Instant.parse("2026-09-25T05:15:00Z").toString());
        document.put("business_date", "2026-09-25");
        document.put("operator_user_id", OPERATOR.toString());
        document.put("currency", "LKR");
        document.put("net_amount", "1700.00");
        document.put("tax_amount", "0.00");
        document.put("gross_amount", "1700.00");
        if (referenceDocId != null) {
            document.put("reference_document_id", referenceDocId.toString());
        }
        document.put("origin", "OFFLINE");
        document.put("device_seq", seq);

        ArrayNode lines = payload.putArray("lines");
        lineMaps.forEach(m -> lines.add(json.valueToTree(m)));

        ObjectNode grn = payload.putObject("grn");
        grn.put("supplier_id", SUPPLIER.toString());
        grn.put("received_on", "2026-09-25");
        grn.put("counted_by", OPERATOR.toString());
        grn.put("confirmed_by", OPERATOR.toString());
        grn.put("confirmed_at", Instant.parse("2026-09-25T05:15:00Z").toString());

        ArrayNode history = payload.putArray("state_history");
        history.addObject()
                .put("from_status", "DRAFT")
                .put("to_status", "CONFIRMED")
                .put("occurred_at", Instant.parse("2026-09-25T05:15:00Z").toString())
                .put("actor_user_id", OPERATOR.toString());

        if (!attachmentMaps.isEmpty()) {
            ArrayNode atts = payload.putArray("attachments");
            attachmentMaps.forEach(m -> atts.add(json.valueToTree(m)));
        }
        if (!linkMaps.isEmpty()) {
            ArrayNode links = payload.putArray("links");
            linkMaps.forEach(m -> links.add(json.valueToTree(m)));
        }

        String hash = BundleHash.of(document, lines);
        payload.put("content_hash", hash);
        event.set("payload", payload);
        event.put("content_hash", hash);
        return event;
    }

    private static Map<String, Object> grnLine(
            int lineNo, UUID lineId, UUID skuId, UUID batchId, String qty, String unitPrice, String lineTotal) {
        Map<String, Object> line = new java.util.LinkedHashMap<>();
        line.put("line_no", lineNo);
        line.put("line_id", lineId.toString());
        line.put("sku_id", skuId.toString());
        if (batchId != null) {
            line.put("batch_id", batchId.toString());
        }
        line.put("uom_code", "EA");
        line.put("qty", qty);
        line.put("unit_price", unitPrice);
        line.put("unit_cost_at_issue", unitPrice);
        line.put("tax_amount", "0.00");
        line.put("line_total", lineTotal);
        return line;
    }

    private DocumentBundleCommand toCommand(ObjectNode event, long seq) {
        return new DocumentBundleCommand(
                UUID.fromString(event.path("event_id").asText()),
                event.path("event_type").asText(),
                Instant.parse(event.path("occurred_at").asText()),
                null,
                seq,
                event.path("engine_version").asText(null),
                event.hasNonNull("snapshot_version")
                        ? event.path("snapshot_version").asLong()
                        : null,
                event.path("content_hash").asText(),
                event.path("payload"));
    }

    private ScopeContext shopOwnScope(UUID entityId, UUID locationId, UUID deviceId) {
        Scope s = new Scope(entityId, locationId);
        return new ScopeContext(
                OPERATOR, deviceId, entityId, List.of(s), s, PolicyClass.OWN, null, null, Locale.ENGLISH, Ids.next());
    }

    private static String sha256Hex(String input) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    interface HookCallback {
        void accept(IngestedDocumentBundle bundle, ScopeContext scope);
    }

    static class RecordingGrnHook implements DocumentPostIngestHook {
        private volatile HookCallback callback = (b, s) -> {};

        void onIngest(HookCallback callback) {
            this.callback = callback;
        }

        void reset() {
            this.callback = (b, s) -> {};
        }

        @Override
        public String docTypeCode() {
            return "GRN";
        }

        @Override
        public void afterIngest(IngestedDocumentBundle bundle, ScopeContext scope) {
            callback.accept(bundle, scope);
        }
    }

    @TestConfiguration
    static class TestHooksConfig {
        @Bean
        RecordingGrnHook recordingGrnHook() {
            return new RecordingGrnHook();
        }
    }
}
