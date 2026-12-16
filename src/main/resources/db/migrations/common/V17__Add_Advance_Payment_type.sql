ALTER TABLE advance_record_payments
 ADD COLUMN payment_type varchar(20);

COMMENT ON COLUMN advance_record_payments.payment_type IS 'Repayment type: INITIAL_PAYMENT, REVERSAL_PAYMENT, REPAYMENT. [Sensitivity: NONE]';

UPDATE advance_record_payments arp
SET payment_type = 'REPAYMENT'
where arp.posting_type = 'DR';

WITH ranked_credits AS (
    SELECT
        arp.id,
        ROW_NUMBER() OVER (
            PARTITION BY arp.advance_record_id
            ORDER BY arp.timestamp, arp.id
            ) AS rn,
        EXISTS (
            SELECT 1
            FROM advance_balance_migrations abm
            WHERE abm.advance_record_id = arp.advance_record_id
        ) AS is_migrated
    FROM advance_record_payments arp
    WHERE arp.posting_type = 'CR'
)
UPDATE advance_record_payments arp
SET payment_type = CASE
       WHEN NOT rc.is_migrated AND rc.rn = 1 THEN 'INITIAL_PAYMENT'
       ELSE 'REVERSAL_PAYMENT'
    END
FROM ranked_credits rc
WHERE arp.id = rc.id;

ALTER TABLE advance_record_payments
    ALTER COLUMN payment_type SET NOT NULL;