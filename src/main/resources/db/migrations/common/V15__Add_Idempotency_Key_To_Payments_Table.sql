ALTER TABLE advance_record_payments
    add idempotency_key uuid default null,
    add constraint uq_idempotency_key unique (idempotency_key)
;

COMMENT ON COLUMN advance_record_payments.idempotency_key IS 'A UUIDv7 the idempotency key of the advance payment. [Sensitivity: NONE]';