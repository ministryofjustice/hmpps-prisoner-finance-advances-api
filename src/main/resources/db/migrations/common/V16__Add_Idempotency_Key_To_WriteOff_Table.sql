ALTER TABLE advance_write_off
    add idempotency_key uuid default null,
    add constraint uq_idempotency_key_write_offs unique (idempotency_key)
;

COMMENT ON COLUMN advance_write_off.idempotency_key IS 'A UUIDv7 the idempotency key of the write-off payment. [Sensitivity: NONE]';