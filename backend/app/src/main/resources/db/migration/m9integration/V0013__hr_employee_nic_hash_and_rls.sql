-- W5-10: Remove clear-text NIC from integration.hr_employee (replace with keyed HMAC hash + last4)
-- and restrict HR/attendance/overtime/payroll RLS policies to OWN entity only.

ALTER TABLE integration.hr_employee
    ADD COLUMN IF NOT EXISTS nic_hash   text,
    ADD COLUMN IF NOT EXISTS nic_key_id text,
    ADD COLUMN IF NOT EXISTS nic_last4  varchar(4);

ALTER TABLE integration.hr_employee
    DROP COLUMN IF EXISTS nic;

GRANT UPDATE (nic_hash, nic_key_id, nic_last4) ON integration.hr_employee TO app_rw;

-- Restrict HR/attendance/overtime/payroll tables to OWN entity only (no cross-society access)
DROP POLICY IF EXISTS fed_view ON integration.hr_employee;
DROP POLICY IF EXISTS ext_view ON integration.hr_employee;

DROP POLICY IF EXISTS fed_view ON integration.attendance_record;
DROP POLICY IF EXISTS ext_view ON integration.attendance_record;

DROP POLICY IF EXISTS fed_view ON integration.overtime_calculation;
DROP POLICY IF EXISTS ext_view ON integration.overtime_calculation;

DROP POLICY IF EXISTS fed_view ON integration.payroll_contribution;
DROP POLICY IF EXISTS ext_view ON integration.payroll_contribution;
