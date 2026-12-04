export type OrderStatus = 'PENDING_PAYMENT' | 'CONFIRMED' | 'CANCELLED' | 'FAILED' | 'FULFILLED';

export interface OrderSummary {
  id: string;
  orderNumber: string;
  customerId: string;
  status: OrderStatus;
  currency: string;
  totalAmount: number;
  createdAt: string;
  updatedAt: string;
}

export interface LineItem {
  sku: string;
  productName: string;
  quantity: number;
  unitPrice: number;
  discountAmount?: number;
  taxAmount?: number;
}

export interface Order extends OrderSummary {
  subtotal: number;
  discountAmount: number;
  taxAmount: number;
  shippingAmount: number;
  items: (LineItem & { id: string; lineNumber: number; lineTotal: number })[];
}

export interface Checkout {
  customerId: string;
  currency: string;
  shippingAmount: number;
  items: LineItem[];
}

export interface OrderPage {
  content: OrderSummary[];
  page: { number: number; size: number; totalElements: number; totalPages: number };
}

export class ApiError extends Error {
  constructor(public readonly status: number, message: string) {
    super(message);
  }
}

const apiBase = (import.meta.env.VITE_API_BASE_URL ?? '/api').replace(/\/$/, '');

async function request<T>(path: string, options?: RequestInit): Promise<T> {
  let response: Response;
  try {
    response = await fetch(apiBase + path, options);
  } catch (cause) {
    if (options?.signal?.aborted) throw cause;
    throw new ApiError(0, 'Could not reach the Order Service. Check the connection and try again.');
  }
  if (!response.ok) {
    const problem = await response.json().catch(() => null);
    const errors: string[] = Array.isArray(problem?.errors)
      ? problem.errors.filter((entry: { field?: string; message?: string }) => entry?.field && entry?.message)
        .map((entry: { field: string; message: string }) => `${entry.field} ${entry.message}`)
      : [];
    const fallback = response.status >= 500
      ? 'The Order Service is temporarily unavailable. Try again.'
      : `The request could not be completed (HTTP ${response.status}).`;
    throw new ApiError(response.status, errors.join('. ') || problem?.detail || fallback);
  }
  try {
    return await response.json() as T;
  } catch {
    throw new ApiError(response.status, 'The Order Service returned an unexpected response.');
  }
}

export function fetchOrders(customer: string, page: number, sort: string, signal: AbortSignal) {
  const query = new URLSearchParams({ page: String(page), size: '10', sort });
  return request<OrderPage>(`/customers/${encodeURIComponent(customer)}/orders?${query}`, { signal });
}

export function fetchOrder(id: string, signal: AbortSignal) {
  return request<Order>(`/orders/${encodeURIComponent(id)}`, { signal });
}

export function createOrder(checkout: Checkout, key: string) {
  return request<Order>('/orders', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'Idempotency-Key': key },
    body: JSON.stringify(checkout),
  });
}
