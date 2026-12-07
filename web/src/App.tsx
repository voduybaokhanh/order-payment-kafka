import { useEffect, useState } from "react";
import { OrderDetail } from "./OrderDetail";
import { OrderForm } from "./OrderForm";
import { OrdersTable } from "./OrdersTable";

const DETAIL = /^#\/orders\/(.+)$/;

export function App() {
  const [hash, setHash] = useState(window.location.hash);
  const [refreshKey, setRefreshKey] = useState(0);
  useEffect(() => {
    const on = () => setHash(window.location.hash);
    window.addEventListener("hashchange", on);
    return () => window.removeEventListener("hashchange", on);
  }, []);

  const match = DETAIL.exec(hash);
  return (
    <>
      <header className="masthead">
        <h1>
          <a href="#/">
            <span className="lamp" aria-hidden="true" />
            OrderFlow
          </a>
        </h1>
        <p>Event-driven orders over Kafka · demo, synthetic data</p>
      </header>
      <main className={match ? "single" : "split"}>
        {match ? (
          <OrderDetail id={decodeURIComponent(match[1])} />
        ) : (
          <>
            <OrderForm onCreated={() => setRefreshKey((k) => k + 1)} />
            <OrdersTable refreshKey={refreshKey} />
          </>
        )}
      </main>
    </>
  );
}
