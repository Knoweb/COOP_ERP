package lk.coopfed.knoweb.kernel.internal.sync;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lk.coopfed.knoweb.kernel.api.AuditFacade;
import lk.coopfed.knoweb.kernel.api.DocumentBaseRepository;
import lk.coopfed.knoweb.kernel.api.DocumentBundleCommand;
import lk.coopfed.knoweb.kernel.api.DocumentPostIngestHook;
import lk.coopfed.knoweb.kernel.api.DocumentType;
import lk.coopfed.knoweb.kernel.api.DocumentTypes;
import lk.coopfed.knoweb.kernel.api.EventPublisher;
import lk.coopfed.knoweb.kernel.api.Ids;
import lk.coopfed.knoweb.kernel.api.IngestedDocumentBundle;
import lk.coopfed.knoweb.kernel.api.NumberingService;
import lk.coopfed.knoweb.kernel.api.PolicyClass;
import lk.coopfed.knoweb.kernel.api.ProblemException;
import lk.coopfed.knoweb.kernel.api.Scope;
import lk.coopfed.knoweb.kernel.api.ScopeContext;
import lk.coopfed.knoweb.kernel.api.SeriesScope;
import lk.coopfed.knoweb.kernel.internal.document.BundleHash;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/** Unit tests for {@link KernelDocumentBundleHandler} routing, hook registry, and input guards. */
class DocumentBundleHandlerUnitTest {

    private final ObjectMapper json = new ObjectMapper();
    private final UUID entity = Ids.next();
    private final UUID shop = Ids.next();
    private final UUID device = Ids.next();
    private final UUID operator = Ids.next();

    private DocumentTypes documentTypes;
    private KernelDocumentBundleHandler handler;

    @BeforeEach
    void setUp() {
        documentTypes = mock(DocumentTypes.class);
        when(documentTypes.find("GRN"))
                .thenReturn(Optional.of(new DocumentType(
                        "GRN",
                        "Goods received note",
                        null,
                        null,
                        SeriesScope.LOCATION,
                        "BUYER",
                        true,
                        false,
                        true,
                        "m4trading")));
        handler = newHandler(List.of());
    }

    private KernelDocumentBundleHandler newHandler(List<DocumentPostIngestHook> hooks) {
        return new KernelDocumentBundleHandler(
                mock(JdbcTemplate.class),
                mock(DocumentBaseRepository.class),
                documentTypes,
                mock(NumberingService.class),
                mock(AuditFacade.class),
                mock(EventPublisher.class),
                Clock.fixed(Instant.parse("2026-09-25T05:15:00Z"), ZoneOffset.UTC),
                "Asia/Colombo",
                hooks);
    }

    @Test
    void handlesGrnAndRegisteredPostIngestHooksWithoutAffectingLegacyBundles() {
        assertThat(handler.handles("GRN", "grn.confirmed")).isTrue();
        assertThat(handler.handles("GRN", "grn.captured")).isTrue();
        assertThat(handler.handles("RCT", "receipt.issued")).isFalse();
        assertThat(handler.handles("CNT", "count.recorded")).isFalse();
        assertThat(handler.handles(null, "grn.confirmed")).isFalse();

        DocumentPostIngestHook rctVoidHook = new DocumentPostIngestHook() {
            @Override
            public String docTypeCode() {
                return "RCT";
            }

            @Override
            public Set<String> eventTypes() {
                return Set.of("receipt.voided.v1");
            }

            @Override
            public void afterIngest(IngestedDocumentBundle bundle, ScopeContext scope) {}
        };
        KernelDocumentBundleHandler withHook = newHandler(List.of(rctVoidHook));
        assertThat(withHook.handles("RCT", "receipt.voided")).isTrue();
        assertThat(withHook.handles("RCT", "receipt.issued")).isFalse();
    }

    @Test
    void duplicateHookRegistrationFailsAtConstruction() {
        DocumentPostIngestHook first = new DocumentPostIngestHook() {
            @Override
            public String docTypeCode() {
                return "GRN";
            }

            @Override
            public void afterIngest(IngestedDocumentBundle bundle, ScopeContext scope) {}
        };
        assertThatThrownBy(() -> newHandler(List.of(first, first)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Duplicate default DocumentPostIngestHook");
    }

    @Test
    void validateGuardsScopeHashOriginDocTypeAndShape() {
        ScopeContext own = new ScopeContext(
                operator,
                device,
                entity,
                List.of(new Scope(entity, shop)),
                new Scope(entity, shop),
                PolicyClass.OWN,
                null,
                null,
                Locale.ENGLISH,
                Ids.next());
        ScopeContext fedView = new ScopeContext(
                operator,
                null,
                entity,
                List.of(),
                new Scope(entity, null),
                PolicyClass.FEDERATION_VIEW,
                null,
                null,
                Locale.ENGLISH,
                Ids.next());

        ObjectNode validPayload = validGrnPayload();
        String hash = BundleHash.of(validPayload.get("document"), validPayload.get("lines"));
        DocumentBundleCommand validCmd = new DocumentBundleCommand(
                Ids.next(), "grn.confirmed.v1", Instant.now(), null, 1L, "1.5.0", 10L, hash, validPayload);

        // Valid payload passes pre-validation cleanly under both OWN and DEVICE policy classes
        handler.validate(validCmd, own);
        ScopeContext deviceScope = new ScopeContext(
                null,
                device,
                entity,
                List.of(new Scope(entity, shop)),
                new Scope(entity, shop),
                PolicyClass.DEVICE,
                Set.of(),
                null,
                Locale.ENGLISH,
                Ids.next());
        handler.validate(validCmd, deviceScope);

        // Non-OWN scope rejected
        assertThatThrownBy(() -> handler.validate(validCmd, fedView))
                .isInstanceOf(ProblemException.class)
                .hasMessageContaining("document.bundle.scope_invalid");

        // Mismatched content hash rejected
        DocumentBundleCommand badHash = new DocumentBundleCommand(
                Ids.next(), "grn.confirmed.v1", Instant.now(), null, 1L, "1.5.0", 10L, "0".repeat(64), validPayload);
        assertThatThrownBy(() -> handler.validate(badHash, own))
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e)
                                .parameters()
                                .get("reason")
                                .toString())
                        .contains("content_hash"));

        // Non-OFFLINE origin rejected
        ObjectNode onlinePayload = validPayload.deepCopy();
        ((ObjectNode) onlinePayload.get("document")).put("origin", "ONLINE");
        String onlineHash = BundleHash.of(onlinePayload.get("document"), onlinePayload.get("lines"));
        DocumentBundleCommand onlineOrigin = new DocumentBundleCommand(
                Ids.next(), "grn.confirmed.v1", Instant.now(), null, 1L, "1.5.0", 10L, onlineHash, onlinePayload);
        assertThatThrownBy(() -> handler.validate(onlineOrigin, own))
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e)
                                .parameters()
                                .get("reason")
                                .toString())
                        .contains("OFFLINE"));

        // Unknown document type rejected
        ObjectNode unknownTypePayload = validPayload.deepCopy();
        ((ObjectNode) unknownTypePayload.get("document")).put("doc_type_code", "NOPE");
        String unknownHash = BundleHash.of(unknownTypePayload.get("document"), unknownTypePayload.get("lines"));
        DocumentBundleCommand unknownType = new DocumentBundleCommand(
                Ids.next(), "grn.confirmed.v1", Instant.now(), null, 1L, "1.5.0", 10L, unknownHash, unknownTypePayload);
        assertThatThrownBy(() -> handler.validate(unknownType, own))
                .isInstanceOf(ProblemException.class)
                .hasMessageContaining("document.type_unknown");
    }

    @Test
    void bundleShapeValidatesOptionalHistoryLinksAndAttachmentsWhenPresent() {
        ObjectNode payload = validGrnPayload();
        assertThat(BundleShape.problemWith(payload)).isNull();

        ObjectNode badHistory = payload.deepCopy();
        badHistory.putArray("state_history").addObject().put("from_status", "DRAFT");
        assertThat(BundleShape.problemWith(badHistory)).contains("to_status");

        ObjectNode badLink = payload.deepCopy();
        badLink.putArray("links")
                .addObject()
                .put("to_document_id", Ids.next().toString())
                .put("link_type", "NOPE");
        assertThat(BundleShape.problemWith(badLink)).contains("link_type");

        ObjectNode badAtt = payload.deepCopy();
        badAtt.putArray("attachments").addObject().put("attachment_id", "not-a-uuid");
        assertThat(BundleShape.problemWith(badAtt)).contains("attachment_id");
    }

    private ObjectNode validGrnPayload() {
        ObjectNode payload = json.createObjectNode();
        ObjectNode doc = payload.putObject("document");
        doc.put("document_id", Ids.next().toString());
        doc.put("doc_type_code", "GRN");
        doc.put("series_id", Ids.next().toString());
        doc.put("doc_number", 1L);
        doc.put("doc_number_display", "M001-K08S1-GRN-0000001");
        doc.put("owner_entity_id", entity.toString());
        doc.put("location_id", shop.toString());
        doc.put("device_id", device.toString());
        doc.put("issued_at", "2026-09-25T05:15:00Z");
        doc.put("business_date", "2026-09-25");
        doc.put("currency", "LKR");
        doc.put("net_amount", "100.00");
        doc.put("tax_amount", "0.00");
        doc.put("gross_amount", "100.00");
        doc.put("origin", "OFFLINE");
        doc.put("device_seq", 1L);
        ArrayNode lines = payload.putArray("lines");
        lines.addObject()
                .put("line_no", 1)
                .put("sku_id", Ids.next().toString())
                .put("uom_code", "EA")
                .put("qty", "1.000")
                .put("unit_price", "100.0000")
                .put("line_total", "100.00");
        return payload;
    }
}
