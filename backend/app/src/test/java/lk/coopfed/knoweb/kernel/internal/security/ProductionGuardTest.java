package lk.coopfed.knoweb.kernel.internal.security;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ProductionGuardTest {

    private static final String VALID_PROD_ISSUER = "https://app.coopfed.lk/auth/realms/coop";

    @Test
    @DisplayName("In demo/development mode, shortcuts and demo features do not cause validation failure")
    void demoModeAllowsDevelopmentSettings() {
        ProductionGuard guard = new ProductionGuard(
                false,
                "demo",
                true, // passwordReauthCounts
                true, // demoLoad
                true, // historicalTime
                true, // helloEnabled
                true, // migrationOutOfOrder
                "http://localhost:8085/realms/coop");

        assertThatCode(guard::validate).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Production mode accepts completely valid production settings")
    void productionModePassesWithValidSettings() {
        ProductionGuard guard = new ProductionGuard(true, "prod", false, false, false, false, false, VALID_PROD_ISSUER);

        assertThatCode(guard::validate).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("PRD-03: Production mode strictly refuses password-reauth MFA shortcut")
    void productionRefusesPasswordReauthMfa() {
        ProductionGuard guard = new ProductionGuard(
                true,
                "prod",
                true, // forbidden in prod
                false,
                false,
                false,
                false,
                VALID_PROD_ISSUER);

        assertThatThrownBy(guard::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("coop-erp.security.mfa.password-reauth-counts must be FALSE in production mode");
    }

    @Test
    @DisplayName("PRD-05: Production mode strictly refuses demo data loading")
    void productionRefusesDemoLoad() {
        ProductionGuard guard = new ProductionGuard(
                true,
                "prod",
                false,
                true, // forbidden in prod
                false,
                false,
                false,
                VALID_PROD_ISSUER);

        assertThatThrownBy(guard::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("coop-erp.demo.load must be FALSE in production mode");
    }

    @Test
    @DisplayName("PRD-05: Production mode strictly refuses historical time")
    void productionRefusesHistoricalTime() {
        ProductionGuard guard = new ProductionGuard(
                true,
                "prod",
                false,
                false,
                true, // forbidden in prod
                false,
                false,
                VALID_PROD_ISSUER);

        assertThatThrownBy(guard::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("coop-erp.demo.historical-time must be FALSE in production mode");
    }

    @Test
    @DisplayName("PRD-18: Production mode strictly disables sample hello module")
    void productionRefusesHelloEnabled() {
        ProductionGuard guard = new ProductionGuard(
                true,
                "prod",
                false,
                false,
                false,
                true, // forbidden in prod
                false,
                VALID_PROD_ISSUER);

        assertThatThrownBy(guard::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("coop-erp.hello.enabled must be FALSE in production mode");
    }

    @Test
    @DisplayName("PRD-17: Production mode strictly enforces migration order")
    void productionRefusesOutOfOrderMigrations() {
        ProductionGuard guard = new ProductionGuard(
                true,
                "prod",
                false,
                false,
                false,
                false,
                true, // forbidden in prod
                VALID_PROD_ISSUER);

        assertThatThrownBy(guard::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("coop-erp.migration.out-of-order must be FALSE in production mode");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "https://203-0-113-5.sslip.io/auth/realms/coop",
                "http://203.0.113.5.sslip.io/realms/coop",
                "https://test.sslip.io"
            })
    @DisplayName("PRD-01: Production mode strictly refuses dynamic sslip.io issuer domains")
    void productionRefusesSslipIoIssuer(String issuer) {
        ProductionGuard guard = new ProductionGuard(true, "prod", false, false, false, false, false, issuer);

        assertThatThrownBy(guard::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("sslip.io");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "http://localhost:8085/realms/coop",
                "https://sub.localhost/auth",
                "http://127.0.0.1:8080/realms/coop",
                "http://[::1]:8080/auth"
            })
    @DisplayName("PRD-01: Production mode strictly refuses loopback issuer addresses")
    void productionRefusesLoopbackIssuer(String issuer) {
        ProductionGuard guard = new ProductionGuard(true, "prod", false, false, false, false, false, issuer);

        assertThatThrownBy(guard::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("localhost/loopback");
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://192.168.1.50:8080/auth", "https://10.0.0.1/auth"})
    @DisplayName("PRD-01: Production mode strictly refuses raw IP address issuers")
    void productionRefusesRawIpIssuer(String issuer) {
        ProductionGuard guard = new ProductionGuard(true, "prod", false, false, false, false, false, issuer);

        assertThatThrownBy(guard::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("raw IPv4 address");
    }
}
