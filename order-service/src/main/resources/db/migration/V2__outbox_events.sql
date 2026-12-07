-- Written in the same transaction as the order; a relay publishes rows to Kafka afterwards.
CREATE TABLE outbox_events (
    id          UUID PRIMARY KEY,
    topic       VARCHAR(200) NOT NULL,
    event_key   VARCHAR(200) NOT NULL,
    payload     TEXT         NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL,
    sent_at     TIMESTAMPTZ
);

-- The relay only ever scans unsent rows.
CREATE INDEX idx_outbox_events_unsent ON outbox_events (created_at, id) WHERE sent_at IS NULL;
