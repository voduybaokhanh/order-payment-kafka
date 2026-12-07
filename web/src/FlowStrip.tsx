import type { OrderStatus } from "./api";

type Counts = { pending: number; paid: number; failed: number };

/**
 * Lifecycle of an order across the two services, drawn from order status only.
 * Status cannot tell where a pending event is, so legs show "waiting", never a position.
 */
export function FlowStrip({
  counts,
  status,
}: {
  counts?: Counts;
  status?: OrderStatus;
}) {
  const pending = status ? status === "PENDING" : (counts?.pending ?? 0) > 0;
  const settled = status ? status === "PAID" : (counts?.paid ?? 0) > 0;
  const declined = status
    ? status === "PAYMENT_FAILED"
    : (counts?.failed ?? 0) > 0;
  const decided = settled || declined;

  return (
    <figure
      className="route"
      aria-label="Order lifecycle across services, derived from order status"
    >
      <ol>
        <li className="station on">
          <span className="node" aria-hidden="true" />
          <span className="station-name">Order placed</span>
          <span className="station-sub">order-service</span>
        </li>
        <li className={`leg${pending ? " live" : ""}`} aria-hidden="true">
          <span className="topic">orders.created</span>
        </li>
        <li className={`station${decided ? " on" : pending ? " wait" : ""}`}>
          <span className="node" aria-hidden="true" />
          <span className="station-name">Payment decided</span>
          <span className="station-sub">payment-service</span>
        </li>
        <li className={`leg${decided ? " done" : ""}`} aria-hidden="true">
          <span className="topic">payments.processed</span>
        </li>
        <li
          className={`station${settled ? " on ok" : declined ? " on bad" : ""}`}
        >
          <span className="node" aria-hidden="true" />
          <span className="station-name">Result recorded</span>
          <span className="station-sub">
            {counts
              ? `${counts.paid} settled · ${counts.failed} declined · ${counts.pending} in flight`
              : settled
                ? "Settled"
                : declined
                  ? "Declined"
                  : "Waiting for payment"}
          </span>
        </li>
      </ol>
    </figure>
  );
}
