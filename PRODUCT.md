# Product

<!-- impeccable:product-schema 1 -->

## Platform

web

## Users

Primary: recruiters and hiring managers skimming README screenshots of a public portfolio repo, deciding in seconds whether the author builds real systems. Secondary: engineers who run `docker compose up`, place an order and watch the async flow work.

## Product Purpose

OrderFlow is a demo front end for an event-driven order and payment system (order-service and payment-service talking over Kafka, with retry and dead-letter handling). It lets a visitor place an order and watch it move from PENDING to PAID or PAYMENT_FAILED as the payment service handles the event. Success: the screenshot alone reads as a credible, finished system, and the live flow is obvious when run.

## Positioning

The screen shows an asynchronous, message-driven order lifecycle, not a CRUD list: the status of an order changes by itself, a moment after it is placed.

## Operating Context

Screens: create-order form, orders table that polls every 2s while any order is PENDING, order detail that polls until the status is final. Amount above 10000 is declined by the simulated payment gateway. All data in the demo is synthetic.

## Capabilities and Constraints

- API (via `/api`): POST /orders, GET /orders (newest first, max 50, optional customerId), GET /orders/{id}. Order fields: id, customerId, amount, status, createdAt. No event or payment-detail data is exposed.
- Statuses: PENDING, PAID, PAYMENT_FAILED. A lifecycle strip may be derived from status only; no invented event data.
- Existing behavior, the API client and the 10 vitest tests must keep working.

## Brand Commitments

Name stays "OrderFlow". No logo or palette exists.

## Evidence on Hand

No customers, metrics or testimonials; none may be invented. Screenshots are produced from the running demo.

## Product Principles

1. Show the async mechanism, not just rows.
2. Status is never color alone.
3. Honest demo: synthetic data stays labelled, nothing claimed that the backend does not do.
4. Looks finished in one screenshot, still fast to operate.

## Accessibility & Inclusion

Keep WCAG AA contrast, visible focus, keyboard operation, status conveyed by text/shape plus color, reduced-motion respected.
