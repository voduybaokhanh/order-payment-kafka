import { ApiError, getOrder } from "./api";
import { FlowStrip } from "./FlowStrip";
import { StatusBadge } from "./StatusBadge";
import { usePolledFetch } from "./usePolledFetch";

export function OrderDetail({ id }: { id: string }) {
  const { data, error, loading } = usePolledFetch(
    () => getOrder(id),
    (o) => o.status === "PENDING",
    [id],
  );
  const notFound = error instanceof ApiError && error.status === 404;

  return (
    <section className="panel" aria-labelledby="detail-title">
      <p className="back">
        <a href="#/">← Back to orders</a>
      </p>
      <h2 id="detail-title">Order detail</h2>
      {loading && <p role="status">Loading order…</p>}
      {notFound && (
        <p role="alert" className="banner-error">
          Order not found.
        </p>
      )}
      {error && !notFound && (
        <p role="alert" className="banner-error">
          {error.message}
        </p>
      )}
      {data && !notFound && (
        <>
          <FlowStrip status={data.status} />
          <dl className="detail">
            <dt>Order ID</dt>
            <dd>{data.id}</dd>
            <dt>Customer</dt>
            <dd>{data.customerId}</dd>
            <dt>Amount</dt>
            <dd>{data.amount.toFixed(2)}</dd>
            <dt>Status</dt>
            <dd>
              <StatusBadge status={data.status} />
            </dd>
            <dt>Created</dt>
            <dd>{new Date(data.createdAt).toLocaleString()}</dd>
          </dl>
        </>
      )}
    </section>
  );
}
