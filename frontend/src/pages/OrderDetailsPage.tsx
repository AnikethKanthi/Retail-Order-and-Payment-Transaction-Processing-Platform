import { RefreshCw } from 'lucide-react';
import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router';
import { ApiError, fetchOrder, type Order } from '../api';
import { EmptyState, ErrorState, Loading, Status } from '../components';
import { date, money } from '../format';
import { PaymentStatusPanel } from './PaymentStatusPanel';

export function OrderDetailsPage() {
  const { id } = useParams();
  return <OrderDetails key={id} id={id ?? ''} />;
}

function OrderDetails({ id }: { id: string }) {
  const [result, setResult] = useState<Order | Error | null>(null);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    const abort = new AbortController();
    fetchOrder(id, abort.signal)
      .then(order => { if (!abort.signal.aborted) setResult(order); })
      .catch((error: Error) => { if (!abort.signal.aborted) setResult(error); });
    return () => abort.abort();
  }, [id, attempt]);

  function refresh() {
    setResult(null);
    setAttempt(value => value + 1);
  }

  return (
    <>
      <Link className="back" to="/orders">Order history</Link>
      <header className="page-header">
        <div><h1>Order details</h1>{result && !(result instanceof Error) && <p className="order-id">{result.orderNumber}</p>}</div>
        {result && !(result instanceof Error) && <button type="button" className="button secondary" onClick={refresh}>
          <RefreshCw size={16} aria-hidden="true" /> Refresh status</button>}
      </header>
      {!result ? <Loading>Loading order…</Loading>
        : result instanceof ApiError && result.status === 404 ? <EmptyState title="Order not found"><p>Check the order link and try again.</p></EmptyState>
        : result instanceof Error ? <ErrorState message={result.message} retry={refresh} />
        : <div className="detail-grid">
          <section className="panel items-panel">
            <div className="section-heading"><h2>Order items</h2></div>
            <div className="table-scroll"><table>
              <thead><tr><th>Product</th><th className="number">Quantity</th><th className="number">Unit price</th><th className="number">Total</th></tr></thead>
              <tbody>{result.items.map(item => <tr key={item.id}>
                <td><strong>{item.productName}</strong><small>{item.sku}</small></td>
                <td className="number">{item.quantity}</td><td className="number">{money(item.unitPrice, result.currency)}</td>
                <td className="number">{money(item.lineTotal, result.currency)}</td>
              </tr>)}</tbody>
            </table></div>
            {!result.items.length && <p className="section-heading">This order has no line items.</p>}
          </section>
          <section className="panel summary">
            <h2>Summary</h2>
            <div className="order-lifecycle"><strong>Order status</strong><Status status={result.status} /></div>
            <dl>
              <div><dt>Subtotal</dt><dd>{money(result.subtotal, result.currency)}</dd></div>
              <div><dt>Discount</dt><dd>{money(-result.discountAmount, result.currency)}</dd></div>
              <div><dt>Tax</dt><dd>{money(result.taxAmount, result.currency)}</dd></div>
              <div><dt>Shipping</dt><dd>{money(result.shippingAmount, result.currency)}</dd></div>
              <div className="total"><dt>Total</dt><dd>{money(result.totalAmount, result.currency)}</dd></div>
            </dl>
            <div className="order-meta"><strong>Placed</strong><span>{date(result.createdAt)}</span>
              <strong>Customer ID</strong><span className="order-id">{result.customerId}</span></div>
          </section>
          <PaymentStatusPanel orderId={id} />
        </div>}
    </>
  );
}
