package lk.coopfed.knoweb.m7customers;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import lk.coopfed.knoweb.kernel.api.Ids;
import lk.coopfed.knoweb.kernel.api.PolicyClass;
import lk.coopfed.knoweb.kernel.api.Scope;
import lk.coopfed.knoweb.kernel.api.ScopeContext;
import lk.coopfed.knoweb.testsupport.PostgresIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * W5-09: Proves that M7 loyalty insurance claims are strictly isolated to the
 * owning society (OWN)
 * and are never readable by FEDERATION_VIEW or EXTERNAL_TIMEBOXED sessions.
 */
class LoyaltyInsuranceClaimRlsIntegrationTest extends PostgresIntegrationTest {

        @Autowired
        private JdbcTemplate jdbc;

        @Autowired
        private TransactionTemplate tx;

        @Test
        void insuranceClaimsAreIsolatedToOwnSocietyAndHiddenFromFederationAndExternalViewers() {
                UUID societyA = Ids.next();
                UUID societyB = Ids.next();
                UUID customerId = Ids.next();
                UUID loyaltyId = Ids.next();
                UUID claimId = Ids.next();

        superuserJdbc()
                .update(
                        """
                insert into customers.customer (customer_id, display_name, language, registered_by_entity_id, owner_entity_id)
                values (?, 'Member A', 'en', ?, ?)
                """,
                        customerId,
                        societyA,
                        societyA);

                superuserJdbc().update(
                                """
                                                insert into customers.loyalty_customer (loyalty_id, owner_entity_id, customer_id, member_number, enrolled_at, status)
                                                values (?, ?, ?, ?, now(), 'ACTIVE')
                                                """,
                                loyaltyId,
                                societyA,
                                customerId,
                                "LOY-" + loyaltyId.toString().substring(0, 8));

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

                jdbc.update(
                                """
                                                insert into customers.loyalty_insurance_claim
                                                    (claim_id, owner_entity_id, loyalty_id, customer_id, claim_type, claim_status,
                                                     policy_benefit_amount, incident_date, claimant_relationship, supporting_document_ref)
                                                values (?, ?, ?, ?, 'DEATH_BENEFIT', 'SUBMITTED', ?, ?, 'SPOUSE', 'DOC-001')
                                                """,
                                claimId,
                                societyA,
                                loyaltyId,
                                customerId,
                                new BigDecimal("50000.00"),
                                LocalDate.of(2026, 11, 1));

                // 1. OWN society A can read its claim
                assertThat(countClaimsAs(ownA, claimId)).isEqualTo(1);

                // 2. OWN society B cannot read society A's claim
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
                assertThat(countClaimsAs(ownB, claimId)).isZero();

                // 3. FEDERATION_VIEW cannot read society A's claim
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
                assertThat(countClaimsAs(fedView, claimId)).isZero();

                // 4. EXTERNAL_TIMEBOXED with grant on society A cannot read society A's claim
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
                assertThat(countClaimsAs(extView, claimId)).isZero();
        }

        private int countClaimsAs(ScopeContext scope, UUID claimId) {
                Integer count = tx.execute(status -> {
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
                        return jdbc.queryForObject(
                                        "select count(*) from customers.loyalty_insurance_claim where claim_id = ?",
                                        Integer.class,
                                        claimId);
                });
                return count != null ? count : 0;
        }
}
