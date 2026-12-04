import { Plus } from 'lucide-react';
import { useEffect, useState, type FormEvent } from 'react';
import { Link } from 'react-router';
import { fetchOrders, type OrderPage } from '../api';
import { CustomerField, EmptyState, ErrorState, Loading, Status, useCustomer } from '../components';
import { date, money } from '../format';

type Result = { data: OrderPage } | { error: string } | null;

export function HistoryPage() {
  const { customer, setCustomer } = useCustomer();
  const [draft, setDraft] = useState(customer);
  const [page, setPage] = useState(0);
  const [sort, setSort] = useState('createdAt,desc');
  const [attempt, setAttempt] = useState(0);
  const [result, setResult] = useState<Result>(null);

  useEffect(() => {
    if (!customer) return;
    const abort = new AbortController();
    fetchOrders(customer, page, sort, abort.signal)
      .then(data => { if (!abort.signal.aborted) setResult({ data }); })
      .catch((error: Error) => { if (!abort.signal.aborted) setResult({ error: error.message }); });
    return () => abort.abort();
  }, [customer, page, sort, attempt]);

  function submit(event: FormEvent) {
    event.preventDefault();
    setResult(null);
    setPage(0);
    setCustomer(draft);
    setAttempt(value => value + 1);
  }

  function changePage(next: number) {
    setResult(null);
    setPage(next);
  }

  return (
    <>
      <header className="page-header">
        <div><h1>Order history</h1><p>Find customer orders and track their payment status.</p></div>
        <Link className="button primary" to="/new-order"><Plus size={18} aria-hidden="true" /> Create order</Link>
      </header>
      <form className="panel history-filters" onSubmit={submit}>
        <CustomerField value={draft} setValue={setDraft} />
        <button className="button secondary" type="submit">Find orders</button>
        <label className="field sort">
          Sort by
          <select value={sort} onChange={event => {
            setResult(null);
            setPage(0);
            setSort(event.target.value);
          }}>
            <option value="createdAt,desc">Newest first</option>
            <option value="createdAt,asc">Oldest first</option>
            <option value="totalAmount,desc">Highest total</option>
            <option value="totalAmount,asc">Lowest total</option>
          </select>
        </label>
      </form>

      {!customer ? <EmptyState title="Find a customer’s orders"><p>Enter a customer ID to view their order history.</p></EmptyState>
        : !result ? <Loading>Loading orders…</Loading>
        : 'error' in result ? <ErrorState message={result.error} retry={() => {
          setResult(null);
          setAttempt(value => value + 1);
        }} />
        : !result.data.content.length ? <EmptyState title={page === 0 ? 'No orders found' : 'No orders on this page'}>
          {page === 0 ? <p>Orders for this customer will appear here.</p>
            : <button type="button" className="button secondary" onClick={() => changePage(0)}>First page</button>}
        </EmptyState>
        : <section className="panel">
          <div className="table-scroll">
            <table>
              <thead><tr><th>Order</th><th>Placed</th><th>Status</th><th className="number">Total</th></tr></thead>
              <tbody>{result.data.content.map(order => (
                <tr key={order.id}>
                  <td><Link className="order-link" to={`/orders/${order.id}`}>{order.orderNumber}</Link></td>
                  <td>{date(order.createdAt)}</td>
                  <td><Status status={order.status} /></td>
                  <td className="number">{money(order.totalAmount, order.currency)}</td>
                </tr>
              ))}</tbody>
            </table>
          </div>
          <footer className="pagination">
            <span>{result.data.page.totalElements} {result.data.page.totalElements === 1 ? 'order' : 'orders'}</span>
            <div>
              <button className="button secondary" type="button" disabled={page === 0}
                onClick={() => changePage(page - 1)}>Previous</button>
              <span>Page {page + 1} of {result.data.page.totalPages}</span>
              <button className="button secondary" type="button" disabled={page + 1 >= result.data.page.totalPages}
                onClick={() => changePage(page + 1)}>Next</button>
            </div>
          </footer>
        </section>}
    </>
  );
}
