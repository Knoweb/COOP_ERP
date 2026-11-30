package lk.coopfed.knoweb.kernel.internal.security;

import jakarta.annotation.PostConstruct;
import java.net.URI;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Startup validation guard for the production profile (PRD-01, PRD-03, PRD-05, PRD-17, PRD-18).
 *
 * <p>Ensures that a production server refuses development shortcuts:
 * <ul>
 *   <li>Refuses dynamic or loopback domains such as sslip.io, localhost, or raw IPs in the OIDC issuer (PRD-01).</li>
 *   <li>Refuses the MFA password-reauth shortcut even if the demo ACK is supplied (PRD-03).</li>
 *   <li>Refuses demo data loaders and historical time manipulation (PRD-05).</li>
 *   <li>Refuses out-of-order Flyway migrations (PRD-17).</li>
 *   <li>Refuses enabling the sample hello module (PRD-18).</li>
 * </ul>
 */
@Component
public class ProductionGuard {

    private static final Logger LOG = LoggerFactory.getLogger(ProductionGuard.class);
    private static final Pattern IPV4_PATTERN = Pattern.compile("^[0-9]{1,3}(\\.[0-9]{1,3}){3}$");

    private final boolean production;
    private final String profile;
    private final boolean passwordReauthCounts;
    private final boolean demoLoad;
    private final boolean historicalTime;
    private final boolean helloEnabled;
    private final boolean migrationOutOfOrder;
    private final String oidcIssuer;

    public ProductionGuard(
            @Value("${coop-erp.production:false}") boolean production,
            @Value("${coop-erp.profile:demo}") String profile,
            @Value("${coop-erp.security.mfa.password-reauth-counts:false}") boolean passwordReauthCounts,
            @Value("${coop-erp.demo.load:false}") boolean demoLoad,
            @Value("${coop-erp.demo.historical-time:false}") boolean historicalTime,
            @Value("${coop-erp.hello.enabled:true}") boolean helloEnabled,
            @Value("${coop-erp.migration.out-of-order:false}") boolean migrationOutOfOrder,
            @Value("${coop-erp.security.oidc.issuer:}") String oidcIssuer) {
        this.production = production;
        this.profile = profile;
        this.passwordReauthCounts = passwordReauthCounts;
        this.demoLoad = demoLoad;
        this.historicalTime = historicalTime;
        this.helloEnabled = helloEnabled;
        this.migrationOutOfOrder = migrationOutOfOrder;
        this.oidcIssuer = oidcIssuer;
    }

    public boolean isProduction() {
        return production || "prod".equalsIgnoreCase(profile) || "production".equalsIgnoreCase(profile);
    }

    @PostConstruct
    public void validate() {
        if (!isProduction()) {
            return;
        }

        LOG.info("Validating production deployment profile configuration...");

        // PRD-03: MFA password-reauth shortcut strictly forbidden in production
        if (passwordReauthCounts) {
            throw new IllegalStateException(
                    "coop-erp.security.mfa.password-reauth-counts must be FALSE in production mode (PRD-03). "
                            + "Password reauth cannot satisfy MFA in production.");
        }

        // PRD-05: Demo loader and historical time strictly forbidden in production
        if (demoLoad) {
            throw new IllegalStateException(
                    "coop-erp.demo.load must be FALSE in production mode (PRD-05). Demo loading is not permitted in production.");
        }
        if (historicalTime) {
            throw new IllegalStateException(
                    "coop-erp.demo.historical-time must be FALSE in production mode (PRD-05). Historical time travel is not permitted in production.");
        }

        // PRD-18: Hello sample module strictly disabled in production
        if (helloEnabled) {
            throw new IllegalStateException(
                    "coop-erp.hello.enabled must be FALSE in production mode (PRD-18). Sample hello module must be disabled in production.");
        }

        // PRD-17: Migrations must not be allowed out of order in production
        if (migrationOutOfOrder) {
            throw new IllegalStateException(
                    "coop-erp.migration.out-of-order must be FALSE in production mode (PRD-17). Strict migration order is required in production.");
        }

        // PRD-01: Issuer must not use temporary/dev/sslip.io/localhost domains
        validateProductionIssuer(oidcIssuer);

        LOG.info("Production deployment profile configuration passed.");
    }

    public static void validateProductionIssuer(String issuer) {
        if (issuer == null || issuer.isBlank()) {
            throw new IllegalStateException("OIDC issuer cannot be blank in production mode (PRD-01).");
        }
        String host = issuer.strip();
        try {
            URI uri = URI.create(host);
            if (uri.getHost() != null) {
                host = uri.getHost();
            }
        } catch (Exception ignored) {
            // fallback to string check
        }
        String lowerHost = host.toLowerCase();
        if (lowerHost.contains("sslip.io")) {
            throw new IllegalStateException("Production OIDC issuer cannot use dynamic DNS sslip.io: " + issuer
                    + " (PRD-01). A permanent domain is required.");
        }
        if (lowerHost.equals("localhost")
                || lowerHost.endsWith(".localhost")
                || lowerHost.equals("127.0.0.1")
                || lowerHost.contains("::1")) {
            throw new IllegalStateException("Production OIDC issuer cannot use localhost/loopback: " + issuer
                    + " (PRD-01). A permanent domain is required.");
        }
        if (IPV4_PATTERN.matcher(lowerHost).matches()) {
            throw new IllegalStateException("Production OIDC issuer cannot use raw IPv4 address: " + issuer
                    + " (PRD-01). A permanent FQDN is required.");
        }
        if (lowerHost.contains(":")) {
            throw new IllegalStateException("Production OIDC issuer cannot use raw IPv6 address: " + issuer
                    + " (PRD-01). A permanent FQDN is required.");
        }
    }
}
