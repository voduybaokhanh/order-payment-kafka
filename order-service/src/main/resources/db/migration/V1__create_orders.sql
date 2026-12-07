CREATE TABLE orders (
    id           UUID PRIMARY KEY,
    customer_id  VARCHAR(100)   NOT NULL,
    amount       NUMERIC(12, 2) NOT NULL CHECK (amount > 0),
    status       VARCHAR(20)    NOT NULL,
    created_at   TIMESTAMPTZ    NOT NULL
);

CREATE INDEX idx_orders_customer_id ON orders (customer_id);
