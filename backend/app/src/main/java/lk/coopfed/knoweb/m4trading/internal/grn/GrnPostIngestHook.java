package lk.coopfed.knoweb.m4trading.internal.grn;

import java.util.Set;
import lk.coopfed.knoweb.kernel.api.DocumentPostIngestHook;
import lk.coopfed.knoweb.kernel.api.Handles;
import lk.coopfed.knoweb.kernel.api.IngestedDocumentBundle;
import lk.coopfed.knoweb.kernel.api.ScopeContext;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * M4 Trading post-ingest hook for offline GRN bundles ({@code doc_type_code = GRN}, {@code
 * grn.confirmed.*}; 24A section 7.4). Delegates inside the kernel ingestion transaction to {@link
 * ConfirmOfflineGrnHandler}, which is a {@code @CommandHandler} permitted to write M4 tables and
 * invoke M2's internal {@code BatchRegistration} command.
 */
@Component
@ConditionalOnProperty(name = "coop-erp.m4trading.grn-hook.enabled", havingValue = "true", matchIfMissing = true)
public class GrnPostIngestHook implements DocumentPostIngestHook {

    private final Handles<ConfirmOfflineGrn, Void> confirmOffline;

    GrnPostIngestHook(Handles<ConfirmOfflineGrn, Void> confirmOffline) {
        this.confirmOffline = confirmOffline;
    }

    @Override
    public String docTypeCode() {
        return GrnReads.GRN;
    }

    @Override
    public Set<String> eventTypes() {
        return Set.of("grn.confirmed");
    }

    @Override
    public void afterIngest(IngestedDocumentBundle bundle, ScopeContext scope) {
        confirmOffline.handle(new ConfirmOfflineGrn(bundle), scope);
    }
}
