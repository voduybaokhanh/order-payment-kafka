import type { OrderStatus } from "./api";

const LABEL: Record<OrderStatus, string> = {
  PENDING: "Pending",
  PAID: "Paid",
  PAYMENT_FAILED: "Payment failed",
};
// Shape differs per status so state never relies on color alone.
const LAMP: Record<OrderStatus, string> = {
  PENDING: "○",
  PAID: "✓",
  PAYMENT_FAILED: "✕",
};

/** Split-flap status: one flap cell per letter. The real label stays as visually hidden text. */
export function StatusBadge({ status }: { status: OrderStatus }) {
  const label = LABEL[status];
  return (
    <span className={`flap flap-${status.toLowerCase()}`}>
      <span className="sr-only">{label}</span>
      <span className="flap-lamp" aria-hidden="true">
        {LAMP[status]}
      </span>
      <span className="flap-cells" aria-hidden="true">
        {[...label.toUpperCase()].map((ch, i) => (
          <span
            key={i}
            className={ch === " " ? "cell cell-gap" : "cell"}
            style={{ "--i": i } as React.CSSProperties}
          >
            {ch}
          </span>
        ))}
      </span>
    </span>
  );
}
