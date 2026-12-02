package lk.coopfed.knoweb.m5inventory;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import lk.coopfed.knoweb.kernel.api.Ids;
import lk.coopfed.knoweb.testsupport.PostgresIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * W5-15 & W5-16: Proves that the runtime role (app_rw) cannot invoke inventory.apply_lot_reprice.
 */
class ApplyLotRepriceRevokedIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void runtimeRoleCannotInvokeApplyLotReprice() {
        assertThatThrownBy(() -> jdbc.queryForObject(
                        "select inventory.apply_lot_reprice(?, ?, ?)",
                        Boolean.class,
                        Ids.next(),
                        Ids.next(),
                        new BigDecimal("100.0000")))
                .isInstanceOf(DataAccessException.class)
                .hasRootCauseMessage("ERROR: permission denied for function apply_lot_reprice");
    }
}
