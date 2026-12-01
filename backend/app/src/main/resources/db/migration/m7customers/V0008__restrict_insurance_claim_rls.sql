-- W5-09: Restrict M7 loyalty insurance claims RLS to OWN society only (no cross-society/PDPA exposure)
DROP POLICY IF EXISTS fed_view ON customers.loyalty_insurance_claim;
DROP POLICY IF EXISTS ext_view ON customers.loyalty_insurance_claim;
