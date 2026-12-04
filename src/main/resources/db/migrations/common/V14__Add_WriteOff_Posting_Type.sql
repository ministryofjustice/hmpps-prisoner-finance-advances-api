ALTER TABLE advance_write_off
    ADD COLUMN posting_type VARCHAR(2) NOT NULL default 'DR';

COMMENT ON COLUMN advance_write_off.posting_type IS 'What kind of payment to the writeOff account - CR = CREDIT or DR = DEBIT. [Sensitivity: NONE]';