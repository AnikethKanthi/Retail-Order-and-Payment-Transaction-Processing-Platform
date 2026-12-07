import { useEffect, useState } from 'react';
import { fetchPayments, type Payment, type PaymentStatus } from '../api';
import { ErrorState } from '../components';
import { date, money } from '../format';

const labels: Record<PaymentStatus, string> = {
  PENDING: 'Pending',
  SUCCESS: 'Succeeded',
  FAILED: 'Failed',
  AUTHORIZED: 'Authorized',
  CANCELLED: 'Cancelled',
  PARTIALLY_REFUNDED: 'Partially refunded',
  REFUNDED: 'Refunded',
};

export function PaymentStatusPanel({ orderId }: { orderId: string }) {
  const [result, setResult] = useState<{ payments: Payment[] } | { error: string } | null>(null);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    const abort = new AbortController();
    fetchPayments(orderId, abort.signal)
      .then(payments => { if (!abort.signal.aborted) setResult({ payments }); })
      .catch((error: Error) => { if (!abort.signal.aborted) setResult({ error: error.message }); });
    return () => abort.abort();
  }, [orderId, attempt]);

  return (
    <section className="panel items-panel" aria-labelledby="payment-heading">
      <div className="section-heading"><h2 id="payment-heading">Payment status</h2></div>
      {!result ? <p className="payment-notice" role="status">Loading payment status…</p>
        : 'error' in result ? <div className="payment-notice"><ErrorState message={result.error} retry={() => {
          setResult(null);
          setAttempt(value => value + 1);
        }} /></div>
        : !result.payments.length ? <p className="payment-notice">No payment attempts yet.</p>
        : <div className="table-scroll"><table>
          <thead><tr><th>Attempted</th><th>Status</th><th className="number">Amount</th></tr></thead>
          <tbody>{result.payments.map(payment => <tr key={payment.id}>
            <td>{date(payment.createdAt)}</td>
            <td><span className={`status payment-${payment.status.toLowerCase()}`}>{labels[payment.status] ?? payment.status}</span></td>
            <td className="number">{money(payment.amount, payment.currency)}</td>
          </tr>)}</tbody>
        </table></div>}
    </section>
  );
}
