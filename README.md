# OrderFlow: event-driven orders over Kafka

Two Spring Boot 3 services (Java 21) talk through Kafka. A React board shows each order flip from PENDING to PAID or PAYMENT_FAILED without a page reload.

![OrderFlow board](docs/screenshot.png)

## Order flow

```mermaid
sequenceDiagram
  participant B as Browser
  participant O as Order service
  participant K as Kafka
  participant P as Payment service
  B->>O: Place order
  O->>O: Save order and outbox row in one transaction
  O-->>B: 201, order pending
  O->>K: Relay publishes order created, marks row sent after the broker ack
  K->>P: Deliver order created
  P->>P: Find or create the order's payment
  P->>K: Publish payment result
  K->>O: Deliver payment result
  O->>O: Mark order paid or failed
  B->>O: Poll orders every 2 seconds
```

Topics: `orders.created` and `payments.processed`, keyed by order id so one order is always handled in order.
The outbox row is written with the order, so an order is accepted even while Kafka is down and its event is never lost. Delivery is at-least-once; the payment side dedupes per order.

## Order lifecycle

```mermaid
stateDiagram-v2
  state "Pending payment" as Pending
  state "Paid" as Paid
  state "Payment failed" as Failed
  [*] --> Pending: Order placed
  Pending --> Paid: Gateway accepts
  Pending --> Failed: Amount above 10000 declined
  Paid --> [*]
  Failed --> [*]
```

Only a pending order changes state, so a redelivered or conflicting result never overwrites a final state.

## When a message fails

```mermaid
flowchart TD
  A[Message reaches payment service] --> B{Readable?}
  B -- No --> F[Dead-letter topic orders.created.DLT]
  B -- Yes --> C{Processed?}
  C -- Yes --> D[Payment stored, result published]
  C -- No --> E{Retries left?}
  E -- Yes, wait twice as long --> C
  E -- No, 3 used --> F
```

The retry and dead-letter policy lives once in `common` and both services use it. A duplicate message finds the stored payment and republishes its result instead of charging twice.

## Run it

```bash
cp .env.example .env        # set DB_PASSWORD
docker compose up --build
```

- Web: http://localhost:4200 (nginx serves the SPA and proxies `/api` to the order service)
- Order API: http://localhost:8081 (`POST /orders`, `GET /orders`, `GET /orders/{id}`)

Amounts above 10000 are declined by the simulated payment gateway. All data is synthetic.

## Tests

```bash
scripts/mvn-docker.sh clean test   # only Docker needed: Maven and JDK 21 run in a container
mvn test                           # or locally with JDK 21, Maven and Docker
cd web && npm ci && npm test
```

Testcontainers starts real Postgres and Kafka for the Java tests.

Docker Engine 29 rejects the Testcontainers version bundled with Spring Boot 3.4.1, so the root `pom.xml` pins Testcontainers 1.21.4.

| Module            | Tests | What they prove                                                                                                                                                                                   |
| ----------------- | ----- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `order-service`   | 9     | validation, event published with the order id as key, outbox retries after a broker failure and sends exactly one event, payment result applied once, unknown order goes to the dead-letter topic |
| `payment-service` | 6     | paid and declined paths, duplicate message makes one payment, retry after transient failure, dead-letter after retries, unreadable message                                                        |
| `web`             | 10    | form validation, server errors shown safely, polling starts and stops, detail 404                                                                                                                 |

## Measured (2026-12-07, local machine, one broker)

- Place order to final status, 50 sequential orders: p50 109 ms, p95 212 ms, max 2009 ms (includes the 100 ms outbox poll).
- `payment-service` stopped, 20 orders placed: all 20 stay pending. After it restarts, all 20 reach PAID in 26.4 s (includes JVM start).
- Kafka stopped, 20 orders placed: all 20 get `201` and stay pending. After the broker restarts, all 20 reach PAID in 8.3 s.
- Afterwards: no unsent outbox rows, one payment per order (167 payments for 167 distinct orders).

## Known limits

- The outbox relay polls the database every 100 ms and only publishes `OrderCreated`; change data capture would replace polling at scale.
- One Kafka broker, no authentication, simulated payment gateway.
- No load test, coverage report, CI run or public deployment yet.

## Layout

| Folder            | Role                                                                              |
| ----------------- | --------------------------------------------------------------------------------- |
| `common`          | event records, topic names, retry and dead-letter config                          |
| `order-service`   | REST API, orders and outbox in Postgres, relay to Kafka, consumes payment results |
| `payment-service` | consumes new orders, decides payment, publishes the result                        |
| `web`             | React board (design notes in `DESIGN.md`)                                         |
