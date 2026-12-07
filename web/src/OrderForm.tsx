import { useState, type FormEvent } from "react";
import { ApiError, createOrder, type Order } from "./api";

export function validate(customerId: string, amount: string) {
  const errors: { customerId?: string; amount?: string } = {};
  if (!customerId.trim()) errors.customerId = "Customer ID is required.";
  const a = amount.trim();
  if (!a) errors.amount = "Amount is required.";
  else if (!/^\d+(\.\d{1,2})?$/.test(a))
    errors.amount = "Amount must be a number with at most 2 decimals.";
  else if (Number(a) < 0.01) errors.amount = "Amount must be at least 0.01.";
  return errors;
}

export function OrderForm({
  onCreated,
}: {
  onCreated: (order: Order) => void;
}) {
  const [customerId, setCustomerId] = useState("");
  const [amount, setAmount] = useState("");
  const [errors, setErrors] = useState<ReturnType<typeof validate>>({});
  const [serverError, setServerError] = useState<string>();
  const [submitting, setSubmitting] = useState(false);

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    setServerError(undefined);
    const errs = validate(customerId, amount);
    setErrors(errs);
    if (errs.customerId || errs.amount) return;
    setSubmitting(true);
    try {
      const order = await createOrder({
        customerId: customerId.trim(),
        amount: Number(amount),
      });
      setCustomerId("");
      setAmount("");
      onCreated(order);
    } catch (err) {
      setServerError(
        err instanceof ApiError
          ? err.message
          : "Unexpected error creating the order.",
      );
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <form
      onSubmit={submit}
      noValidate
      aria-labelledby="create-title"
      className="panel counter"
    >
      <h2 id="create-title">Create order</h2>
      <p className="hint">
        Amounts above 10000 are declined by the simulated payment gateway.
      </p>
      <div className="field">
        <label htmlFor="customerId">Customer ID</label>
        <input
          id="customerId"
          value={customerId}
          onChange={(e) => setCustomerId(e.target.value)}
          aria-invalid={!!errors.customerId}
          aria-describedby={errors.customerId ? "customerId-err" : undefined}
        />
        {errors.customerId && (
          <p id="customerId-err" className="field-error">
            {errors.customerId}
          </p>
        )}
      </div>
      <div className="field">
        <label htmlFor="amount">Amount</label>
        <input
          id="amount"
          inputMode="decimal"
          value={amount}
          onChange={(e) => setAmount(e.target.value)}
          aria-invalid={!!errors.amount}
          aria-describedby={errors.amount ? "amount-err" : undefined}
        />
        {errors.amount && (
          <p id="amount-err" className="field-error">
            {errors.amount}
          </p>
        )}
      </div>
      {serverError && (
        <p role="alert" className="banner-error">
          {serverError}
        </p>
      )}
      <button type="submit" disabled={submitting}>
        {submitting ? "Creating…" : "Create order"}
      </button>
    </form>
  );
}
