export type OrderStatus = 'PENDING' | 'PAID' | 'PAYMENT_FAILED';

export interface Order {
  id: string;
  customerId: string;
  amount: number;
  status: OrderStatus;
  createdAt: string;
}

export interface CreateOrderRequest {
  customerId: string;
  amount: number;
}

/** RFC 7807 body; every field optional because proxies may return anything. */
export interface ProblemDetail {
  type?: string;
  title?: string;
  status?: number;
  detail?: string;
  [key: string]: unknown;
}

export class ApiError extends Error {
  constructor(
    message: string,
    readonly status: number,
    readonly problem?: ProblemDetail,
  ) {
    super(message);
    this.name = 'ApiError';
  }
}

const BASE = '/api';

async function toApiError(res: Response): Promise<ApiError> {
  let problem: ProblemDetail | undefined;
  try {
    const body: unknown = await res.json();
    if (body && typeof body === 'object') problem = body as ProblemDetail;
  } catch {
    // Non-JSON error body (e.g. proxy HTML page): fall back to the status line.
  }
  const text =
    (typeof problem?.detail === 'string' && problem.detail) ||
    (typeof problem?.title === 'string' && problem.title) ||
    `Request failed (HTTP ${res.status})`;
  return new ApiError(text, res.status, problem);
}

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  let res: Response;
  try {
    res = await fetch(`${BASE}${path}`, init);
  } catch {
    throw new ApiError('Cannot reach the server. Check your connection.', 0);
  }
  if (!res.ok) throw await toApiError(res);
  return (await res.json()) as T;
}

export function createOrder(body: CreateOrderRequest): Promise<Order> {
  return request<Order>('/orders', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  });
}

export function listOrders(customerId?: string): Promise<Order[]> {
  const q = customerId ? `?customerId=${encodeURIComponent(customerId)}` : '';
  return request<Order[]>(`/orders${q}`);
}

export function getOrder(id: string): Promise<Order> {
  return request<Order>(`/orders/${encodeURIComponent(id)}`);
}
