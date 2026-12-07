import { useState } from "react";
import { listOrders } from "./api";
import { FlowStrip } from "./FlowStrip";
import { StatusBadge } from "./StatusBadge";
import { usePolledFetch } from "./usePolledFetch";

export function OrdersTable({ refreshKey }: { refreshKey: number }) {
  const [input, setInput] = useState("");
  const [filter, setFilter] = useState("");
  const { data, error, loading } = usePolledFetch(
    () => listOrders(filter || undefined),
    (orders) => orders.some((o) => o.status === "PENDING"),
    [filter, refreshKey],
  );
  // API already returns newest first; sort again so the UI never depends on it.
  const orders =
    data && [...data].sort((a, b) => b.createdAt.localeCompare(a.createdAt));
  const counts = {
    pending: orders?.filter((o) => o.status === "PENDING").length ?? 0,
    paid: orders?.filter((o) => o.status === "PAID").length ?? 0,
    failed: orders?.filter((o) => o.status === "PAYMENT_FAILED").length ?? 0,
  };

  return (
    <section className="panel board" aria-labelledby="orders-title">
      <h2 id="orders-title">Orders</h2>
      <FlowStrip counts={counts} />
      <form
        className="filter"
        onSubmit={(e) => {
          e.preventDefault();
          setFilter(input.trim());
        }}
      >
        <label htmlFor="filter">Filter by customer ID</label>
        <input
          id="filter"
          value={input}
          onChange={(e) => setInput(e.target.value)}
        />
        <button type="submit">Apply</button>
      </form>
      {error && (
        <p role="alert" className="banner-error">
          {error.message}
        </p>
      )}
      {loading && <p role="status">Loading orders…</p>}
      {orders && orders.length === 0 && !loading && <p>No orders yet.</p>}
      {orders && orders.length > 0 && (
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th scope="col">Order</th>
                <th scope="col">Customer</th>
                <th scope="col">Amount</th>
                <th scope="col">Status</th>
                <th scope="col" className="col-created">
                  Created
                </th>
              </tr>
            </thead>
            <tbody>
              {orders.map((o) => (
                <tr key={o.id}>
                  <td className="col-id">
                    <a
                      href={`#/orders/${encodeURIComponent(o.id)}`}
                      title={o.id}
                    >
                      {o.id}
                    </a>
                  </td>
                  <td className="col-customer">{o.customerId}</td>
                  <td className="col-amount">{o.amount.toFixed(2)}</td>
                  <td className="col-status">
                    <StatusBadge status={o.status} />
                  </td>
                  <td className="col-created">
                    <time dateTime={o.createdAt}>
                      {new Date(o.createdAt).toLocaleString()}
                    </time>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
}
