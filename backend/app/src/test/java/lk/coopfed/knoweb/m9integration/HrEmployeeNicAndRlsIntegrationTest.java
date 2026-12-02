package lk.coopfed.knoweb.m9integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import lk.coopfed.knoweb.kernel.api.Ids;
import lk.coopfed.knoweb.kernel.api.PolicyClass;
import lk.coopfed.knoweb.kernel.api.Scope;
import lk.coopfed.knoweb.kernel.api.ScopeContext;
import lk.coopfed.knoweb.m9integration.api.RegisterEmployee;
import lk.coopfed.knoweb.m9integration.internal.hr.RegisterEmployeeHandler;
import lk.coopfed.knoweb.m9integration.query.EmployeeQueries;
import lk.coopfed.knoweb.m9integration.query.EmployeeQueries.EmployeeView;
import lk.coopfed.knoweb.testsupport.PostgresIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * W5-10: Proves that M9 employee NICs are stored as keyed HMAC hashes (never clear text),
 * masked in query responses, omitted from audit/events, and strictly isolated per owning entity.
 */
class HrEmployeeNicAndRlsIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    private RegisterEmployeeHandler registerEmployee;

    @Autowired
    private EmployeeQueries employeeQueries;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TransactionTemplate tx;

    @Test
    void employeeNicIsHashedNotStoredInClearTextAndStrictlyIsolatedByRls() {
        UUID societyA = Ids.next();
        UUID societyB = Ids.next();
        String rawNic = "199012345678";

        ScopeContext ownA = new ScopeContext(
                Ids.next(),
                null,
                societyA,
                List.of(new Scope(societyA, null)),
                new Scope(societyA, null),
                PolicyClass.OWN,
                Set.of(),
                null,
                Locale.ENGLISH,
                Ids.next());

        UUID employeeId = inScope(
                ownA,
                () -> registerEmployee.handle(
                        new RegisterEmployee(
                                "EMP-001", "Nimal Perera", rawNic, "EPF-001", new BigDecimal("500.00"), null),
                        ownA));

        // 1. Database stores nic_hash + nic_last4, never clear-text NIC
        String storedHash = inScope(
                ownA,
                () -> jdbc.queryForObject(
                        "select nic_hash from integration.hr_employee where employee_id = ?",
                        String.class,
                        employeeId));
        String storedLast4 = inScope(
                ownA,
                () -> jdbc.queryForObject(
                        "select nic_last4 from integration.hr_employee where employee_id = ?",
                        String.class,
                        employeeId));
        assertThat(storedHash).isNotBlank().doesNotContain(rawNic);
        assertThat(storedLast4).isEqualTo("5678");

        // 2. Query response masks NIC
        EmployeeView view = inScope(ownA, () -> employeeQueries.getEmployee(employeeId, ownA))
                .orElseThrow();
        assertThat(view.nic()).isEqualTo("****5678");

        // 3. Audit and events do not contain raw NIC
        assertThat(kernel.committedAudit().toString()).doesNotContain(rawNic);
        assertThat(kernel.committedEvents().toString()).doesNotContain(rawNic);

        // 4. Cross-society, FEDERATION_VIEW, and EXTERNAL_TIMEBOXED cannot read society A's employee
        ScopeContext ownB = new ScopeContext(
                Ids.next(),
                null,
                societyB,
                List.of(new Scope(societyB, null)),
                new Scope(societyB, null),
                PolicyClass.OWN,
                Set.of(),
                null,
                Locale.ENGLISH,
                Ids.next());
        assertThat(inScope(ownB, () -> employeeQueries.getEmployee(employeeId, ownB)))
                .isEmpty();

        ScopeContext fedView = new ScopeContext(
                Ids.next(),
                null,
                societyB,
                List.of(new Scope(societyB, null)),
                new Scope(societyB, null),
                PolicyClass.FEDERATION_VIEW,
                Set.of(),
                null,
                Locale.ENGLISH,
                Ids.next());
        assertThat(inScope(fedView, () -> employeeQueries.getEmployee(employeeId, fedView)))
                .isEmpty();

        ScopeContext extView = new ScopeContext(
                Ids.next(),
                null,
                societyB,
                List.of(new Scope(societyB, null)),
                new Scope(societyB, null),
                PolicyClass.EXTERNAL_TIMEBOXED,
                Set.of(societyA),
                null,
                Locale.ENGLISH,
                Ids.next());
        assertThat(inScope(extView, () -> employeeQueries.getEmployee(employeeId, extView)))
                .isEmpty();
    }

    private <T> T inScope(ScopeContext scope, java.util.function.Supplier<T> action) {
        return tx.execute(status -> {
            jdbc.queryForObject(
                    "select set_config('app.scope_entity_id', ?, true)",
                    String.class,
                    scope.entityId().toString());
            jdbc.queryForObject("select set_config('app.scope_location_id', '', true)", String.class);
            jdbc.queryForObject(
                    "select set_config('app.scope_class', ?, true)",
                    String.class,
                    scope.policyClass().name());
            String grants = scope.grantedEntities().isEmpty()
                    ? "{}"
                    : "{"
                            + String.join(
                                    ",",
                                    scope.grantedEntities().stream()
                                            .map(UUID::toString)
                                            .toList())
                            + "}";
            jdbc.queryForObject("select set_config('app.granted_entities', ?, true)", String.class, grants);
            return action.get();
        });
    }
}
