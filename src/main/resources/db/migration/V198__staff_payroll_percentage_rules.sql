-- V198: Store percentage vs fixed salary component rules for automatic recalculation when Basic Salary changes

ALTER TABLE staff_payroll_details
    ADD COLUMN IF NOT EXISTS da_type VARCHAR(20) DEFAULT 'AMOUNT',
    ADD COLUMN IF NOT EXISTS da_value NUMERIC(12,2),
    ADD COLUMN IF NOT EXISTS pf_type VARCHAR(20) DEFAULT 'AMOUNT',
    ADD COLUMN IF NOT EXISTS pf_value NUMERIC(12,2),
    ADD COLUMN IF NOT EXISTS tds_type VARCHAR(20) DEFAULT 'AMOUNT',
    ADD COLUMN IF NOT EXISTS tds_value NUMERIC(12,2),
    ADD COLUMN IF NOT EXISTS esic_type VARCHAR(20) DEFAULT 'AMOUNT',
    ADD COLUMN IF NOT EXISTS esic_value NUMERIC(12,2);
