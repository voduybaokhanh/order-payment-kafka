import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { App } from "./App";
import * as api from "./api";

vi.mock("./api", async (orig) => ({
  ...(await orig<typeof import("./api")>()),
  createOrder: vi.fn(),
  listOrders: vi.fn(),
  getOrder: vi.fn(),
}));
const m = vi.mocked(api);

const order = (over: Partial<api.Order> = {}): api.Order => ({
  id: "o-1",
  customerId: "c-1",
  amount: 12.5,
  status: "PENDING",
  createdAt: "2026-01-01T10:00:00Z",
  ...over,
});

let user: ReturnType<typeof userEvent.setup>;
const tick = (ms: number) =>
  act(async () => {
    await vi.advanceTimersByTimeAsync(ms);
  });

beforeEach(() => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
  user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
  window.location.hash = "#/";
});
afterEach(() => {
  vi.useRealTimers();
  vi.resetAllMocks();
});

async function fillAndSubmit(customerId: string, amount: string) {
  if (customerId)
    await user.type(screen.getByLabelText("Customer ID"), customerId);
  if (amount) await user.type(screen.getByLabelText("Amount"), amount);
  await user.click(screen.getByRole("button", { name: "Create order" }));
}

describe("create order form", () => {
  beforeEach(() => m.listOrders.mockResolvedValue([]));

  it("blocks submit and shows field errors for empty, zero and 3-decimal input", async () => {
    render(<App />);
    await fillAndSubmit("", "");
    expect(screen.getByText("Customer ID is required.")).toBeInTheDocument();
    expect(screen.getByText("Amount is required.")).toBeInTheDocument();

    await user.type(screen.getByLabelText("Customer ID"), "c-1");
    await user.type(screen.getByLabelText("Amount"), "0");
    await user.click(screen.getByRole("button", { name: "Create order" }));
    expect(
      screen.getByText("Amount must be at least 0.01."),
    ).toBeInTheDocument();

    await user.clear(screen.getByLabelText("Amount"));
    await user.type(screen.getByLabelText("Amount"), "1.234");
    await user.click(screen.getByRole("button", { name: "Create order" }));
    expect(screen.getByText(/at most 2 decimals/)).toBeInTheDocument();
    expect(m.createOrder).not.toHaveBeenCalled();
  });

  it("shows the server ProblemDetail text for a 400 response", async () => {
    m.createOrder.mockRejectedValue(
      new api.ApiError("amount must be greater than or equal to 0.01", 400),
    );
    render(<App />);
    await fillAndSubmit("c-1", "5");
    expect(await screen.findByRole("alert")).toHaveTextContent(
      "amount must be greater than or equal to 0.01",
    );
  });

  it("shows a 503 broker-down problem as plain text without interpreting markup", async () => {
    const detail = "Broker unavailable <img src=x onerror=alert(1)>";
    m.createOrder.mockRejectedValue(
      new api.ApiError(detail, 503, { status: 503, detail }),
    );
    render(<App />);
    await fillAndSubmit("c-1", "5");
    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent(detail);
    expect(alert.querySelector("img")).toBeNull();
  });
});

describe("orders table polling", () => {
  it("shows a created order as PENDING and flips it to PAID on a later poll", async () => {
    const pending = order();
    m.listOrders.mockResolvedValueOnce([]).mockResolvedValue([pending]);
    m.createOrder.mockResolvedValue(pending);
    render(<App />);
    expect(await screen.findByText("No orders yet.")).toBeInTheDocument();

    await fillAndSubmit("c-1", "12.50");
    expect(await screen.findByText("Pending")).toBeInTheDocument();
    expect(m.createOrder).toHaveBeenCalledWith({
      customerId: "c-1",
      amount: 12.5,
    });

    m.listOrders.mockResolvedValue([order({ status: "PAID" })]);
    await tick(2000);
    expect(await screen.findByText("Paid")).toBeInTheDocument();
    expect(screen.queryByText("Pending")).not.toBeInTheDocument();
  });

  it("stops polling once no order is PENDING", async () => {
    m.listOrders.mockResolvedValue([order({ status: "PAID" })]);
    render(<App />);
    await screen.findByText("Paid");
    const calls = m.listOrders.mock.calls.length;
    await tick(10000);
    expect(m.listOrders).toHaveBeenCalledTimes(calls);
  });

  it("keeps polling every 2s while an order is PENDING", async () => {
    m.listOrders.mockResolvedValue([order()]);
    render(<App />);
    await screen.findByText("Pending");
    const calls = m.listOrders.mock.calls.length;
    await tick(4000);
    expect(m.listOrders.mock.calls.length).toBeGreaterThanOrEqual(calls + 2);
  });

  it("lists newest first and filters by customer ID", async () => {
    m.listOrders.mockResolvedValue([
      order({ id: "old", status: "PAID", createdAt: "2026-01-01T10:00:00Z" }),
      order({ id: "new", status: "PAID", createdAt: "2026-01-02T10:00:00Z" }),
    ]);
    render(<App />);
    await screen.findByText("new");
    const rows = within(screen.getByRole("table")).getAllByRole("row");
    expect(within(rows[1]).getByText("new")).toBeInTheDocument();

    await user.type(screen.getByLabelText("Filter by customer ID"), "c-9");
    await user.click(screen.getByRole("button", { name: "Apply" }));
    await waitFor(() => expect(m.listOrders).toHaveBeenLastCalledWith("c-9"));
  });

  it("shows an error banner when the list request fails", async () => {
    m.listOrders.mockRejectedValue(
      new api.ApiError("Cannot reach the server. Check your connection.", 0),
    );
    render(<App />);
    expect(await screen.findByRole("alert")).toHaveTextContent(
      "Cannot reach the server",
    );
  });
});

describe("order detail", () => {
  it("polls until the order leaves PENDING", async () => {
    window.location.hash = "#/orders/o-1";
    m.getOrder
      .mockResolvedValueOnce(order())
      .mockResolvedValue(order({ status: "PAYMENT_FAILED" }));
    render(<App />);
    expect(await screen.findByText("Pending")).toBeInTheDocument();
    await tick(2000);
    expect(await screen.findByText("Payment failed")).toBeInTheDocument();
    const calls = m.getOrder.mock.calls.length;
    await tick(6000);
    expect(m.getOrder).toHaveBeenCalledTimes(calls);
  });

  it("shows a not-found state for a 404", async () => {
    window.location.hash = "#/orders/missing";
    m.getOrder.mockRejectedValue(new api.ApiError("Order not found", 404));
    render(<App />);
    expect(await screen.findByRole("alert")).toHaveTextContent(
      "Order not found.",
    );
    expect(screen.queryByRole("definition")).not.toBeInTheDocument();
  });
});
