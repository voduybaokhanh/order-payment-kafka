-- S3 key of the payment receipt; NULL until payment-service reports it through SQS.
ALTER TABLE orders ADD COLUMN receipt_key VARCHAR(255);
