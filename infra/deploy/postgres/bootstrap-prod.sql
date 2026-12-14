-- Production bootstrap: minimal dataset for initial deployment (PRD-05, PRD-18)
-- Creates only the Federation entity and the initial administrator role/user.
-- Safe to repeat: ON CONFLICT DO NOTHING.

-- 1. Federation Entity (the legal entity of the Sri Lanka Federation of Multi-Purpose Cooperative Societies)
INSERT INTO party.entity (
    entity_id,
    entity_code,
    entity_type,
    legal_name_en,
    legal_name_si,
    legal_name_ta,
    registration_no,
    vat_registration_no,
    district,
    financial_year_start_month,
    default_language,
    status
)
VALUES (
    '0190f000-0000-7000-8000-000000000001',
    'FED',
    'FEDERATION',
    'Sri Lanka Federation of Multi-Purpose Cooperative Societies',
    'ශ්‍රී ලංකා විවිධ සේවා සමුපකාර සමිති සම්මේලනය',
    'இலங்கை பல்நோக்கு கூட்டுறவுச் சங்கங்களின் கூட்டமைப்பு',
    'REG-FED-001',
    'VAT-FED-001',
    'Colombo',
    1,
    'en',
    'ACTIVE'
)
ON CONFLICT (entity_id) DO NOTHING;

-- 2. Initial Federation Administrator
INSERT INTO security.app_user (
    user_id,
    home_entity_id,
    username,
    display_name,
    language,
    user_kind,
    status,
    pin_hash
)
VALUES (
    '0190f000-0000-7000-8000-0000000000a1',
    '0190f000-0000-7000-8000-000000000001',
    'fed-admin',
    'Federation Administrator',
    'en',
    'BACK_OFFICE',
    'ACTIVE',
    NULL
)
ON CONFLICT (user_id) DO NOTHING;

-- 3. Federation Administrator Role (OWN / FEDERATION_VIEW permissions)
INSERT INTO security.role (
    role_id,
    owner_entity_id,
    name_en,
    is_template,
    role_class,
    status
)
VALUES (
    '0190f000-0000-7000-8000-0000000000r1',
    '0190f000-0000-7000-8000-000000000001',
    'Federation Administrator',
    false,
    'OWN',
    'ACTIVE'
)
ON CONFLICT (role_id) DO NOTHING;

-- Assign all existing permissions of M1/kernel to this role (excluding hello sample module)
INSERT INTO security.role_permission (role_id, permission_code)
SELECT '0190f000-0000-7000-8000-0000000000r1', permission_code
FROM security.permission
WHERE module != 'hello'
ON CONFLICT (role_id, permission_code) DO NOTHING;

-- Grant role to administrator
INSERT INTO security.user_role_assignment (
    assignment_id,
    user_id,
    role_id,
    scope_entity_id,
    scope_location_id
)
VALUES (
    '0190f000-0000-7000-8000-0000000000b1',
    '0190f000-0000-7000-8000-0000000000a1',
    '0190f000-0000-7000-8000-0000000000r1',
    '0190f000-0000-7000-8000-000000000001',
    NULL
)
ON CONFLICT (assignment_id) DO NOTHING;
