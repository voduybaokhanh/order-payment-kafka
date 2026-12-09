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

## Receipts on S3 and SQS

```mermaid
sequenceDiagram
  participant P as Payment service
  participant S as S3 bucket orderflow-receipts
  participant Q as SQS queue receipt-ready
  participant O as Order service
  P->>P: Save the payment
  P->>S: Put receipts/{order id}.json
  P->>Q: Send receipt ready (order id, receipt key)
  Q->>O: Deliver receipt ready
  O->>O: Save the receipt key on the order, then delete the message
  Note over Q,O: A message that fails 3 times moves to receipt-ready-dlq
```

Kafka still carries orders and payment results. The S3 key is built from the order id, so a redelivered event rewrites the same object. SQS delivers at least once, so the order side accepts the same receipt twice.
The AWS SDK reads `AWS_ENDPOINT_URL`; unset it and the same code talks to real AWS. Here it points at [AWS Emulator](https://github.com/aws/aws-emulator), which is for build and test only. Nothing is deployed on AWS.

## Run it

```bash
cp .env.example .env        # set DB_PASSWORD
docker compose up --build
```

- Web: http://localhost:4200 (nginx serves the SPA and proxies `/api` to the order service)
- Order API: http://localhost:8081 (`POST /orders`, `GET /orders`, `GET /orders/{id}`); each order has `receiptKey`, `null` until the receipt arrives, then `receipts/{order id}.json`
- AWS Emulator: 127.0.0.1:9297. The first build downloads its package from AWS, and the Dockerfile is x86_64 only (see the comment in `docker/aws-emulator/Dockerfile` for arm64).

Amounts above 10000 are declined by the simulated payment gateway. All data is synthetic.

## Tests

```bash
scripts/mvn-docker.sh clean test   # only Docker needed: Maven and JDK 21 run in a container
mvn test                           # or locally with JDK 21, Maven and Docker
cd web && npm ci && npm test
```

Testcontainers starts real Postgres, Kafka and AWS Emulator for the Java tests (the emulator image is built from `docker/aws-emulator/Dockerfile`).

Docker Engine 29 rejects the Testcontainers version bundled with Spring Boot 3.4.1, so the root `pom.xml` pins Testcontainers 1.21.4.

| Module            | Tests | What they prove                                                                                                                                                                                                                                                                                                              |
| ----------------- | ----- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `order-service`   | 13    | validation, event published with the order id as key, outbox retries after a broker failure and sends exactly one event, payment result applied once, unknown order goes to the dead-letter topic; receipt key saved and returned, duplicate receipt harmless, unknown order and malformed message reach `receipt-ready-dlq` |
| `payment-service` | 11    | paid and declined paths, duplicate message makes one payment, retry after transient failure, dead-letter after retries, unreadable message; receipt written to S3 and announced on SQS, S3 or SQS failure keeps the payment and dead-letters the event                                                                       |
| `web`             | 10    | form validation, server errors shown safely, polling starts and stops, detail 404                                                                                                                                                                                                                                            |

## Measured (2026-12-07, local machine, one broker, before the S3 and SQS step)

- Place order to final status, 50 sequential orders: p50 109 ms, p95 212 ms, max 2009 ms (includes the 100 ms outbox poll).
- `payment-service` stopped, 20 orders placed: all 20 stay pending. After it restarts, all 20 reach PAID in 26.4 s (includes JVM start).
- Kafka stopped, 20 orders placed: all 20 get `201` and stay pending. After the broker restarts, all 20 reach PAID in 8.3 s.
- Afterwards: no unsent outbox rows, one payment per order (167 payments for 167 distinct orders).

## Known limits

- The outbox relay polls the database every 100 ms and only publishes `OrderCreated`; change data capture would replace polling at scale.
- One Kafka broker, no authentication, simulated payment gateway.
- S3 and SQS run only against AWS Emulator, never against real AWS. The emulator uses a self-signed certificate, so compose gives the services its truststore.
- The web board does not show receipts; `receiptKey` is only in the API.
- No load test, coverage report, CI run or public deployment yet.

## Layout

| Folder            | Role                                                                                           |
| ----------------- | ---------------------------------------------------------------------------------------------- |
| `common`          | event records, topic names, retry and dead-letter config, S3 and SQS clients                   |
| `order-service`   | REST API, orders and outbox in Postgres, relay to Kafka, consumes payment results and receipts |
| `payment-service` | consumes new orders, decides payment, publishes the result, writes the receipt                 |
| `docker`          | AWS Emulator image                                                                             |
| `web`             | React board (design notes in `DESIGN.md`)                                                      |
