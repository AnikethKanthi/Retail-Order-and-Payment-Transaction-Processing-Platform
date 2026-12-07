import { Plus, ShoppingBag, Trash2 } from 'lucide-react';
import { useRef, useState, type FormEvent } from 'react';
import { Link, useNavigate } from 'react-router';
import { createOrder, type Checkout } from '../api';
import { CustomerField, ErrorState, useCustomer } from '../components';
import { money } from '../format';

interface DraftLine {
  id: number;
  sku: string;
  productName: string;
  quantity: string;
  unitPrice: string;
  discountAmount: string;
  taxAmount: string;
}

function blankLine(id: number): DraftLine {
  return { id, sku: '', productName: '', quantity: '1', unitPrice: '', discountAmount: '', taxAmount: '' };
}

function scaledAmount(value: string) {
  const [whole, fraction = ''] = value.split('.');
  return BigInt((whole || '0') + fraction.padEnd(4, '0'));
}

export function NewOrderPage() {
  const navigate = useNavigate();
  const { customer, setCustomer } = useCustomer();
  const [customerId, setCustomerId] = useState(customer);
  const [currency, setCurrency] = useState('USD');
  const [shipping, setShipping] = useState('');
  const [lines, setLines] = useState([blankLine(1)]);
  const [error, setError] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const nextLineId = useRef(2);
  const retry = useRef<{ key: string; body: string } | null>(null);
  const inFlight = useRef(false);

  const subtotal = lines.reduce((sum, line) => sum + Number(line.quantity) * Number(line.unitPrice), 0);
  const discount = lines.reduce((sum, line) => sum + Number(line.discountAmount), 0);
  const tax = lines.reduce((sum, line) => sum + Number(line.taxAmount), 0);

  function update(id: number, field: Exclude<keyof DraftLine, 'id'>, value: string) {
    setLines(current => current.map(line => line.id === id ? { ...line, [field]: value } : line));
  }

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (inFlight.current) return;
    setError('');
    if (lines.some(line => !line.sku.trim() || !line.productName.trim())) {
      setError('Enter a SKU and product name for each item.');
      return;
    }
    const scale = new Intl.NumberFormat(undefined, { style: 'currency', currency }).resolvedOptions().maximumFractionDigits ?? 2;
    const amounts = [shipping, ...lines.flatMap(line => [line.unitPrice, line.discountAmount, line.taxAmount])];
    if (amounts.some(value => value !== '' && (
      !/^(?:\d{1,15}(?:\.\d{1,4})?|\.\d{1,4})$/.test(value)
      || (value.split('.')[1] ?? '').replace(/0+$/, '').length > scale
    ))) {
      setError(`Enter valid monetary amounts for ${currency} with at most ${scale} decimal places.`);
      return;
    }
    if (lines.some(line => scaledAmount(line.discountAmount) > BigInt(Number(line.quantity)) * scaledAmount(line.unitPrice))) {
      setError('An item discount cannot exceed its quantity times unit price.');
      return;
    }
    const checkout: Checkout = {
      customerId,
      currency,
      shippingAmount: Number(shipping),
      items: lines.map(line => ({
        sku: line.sku.trim(), productName: line.productName.trim(), quantity: Number(line.quantity),
        unitPrice: Number(line.unitPrice), discountAmount: Number(line.discountAmount), taxAmount: Number(line.taxAmount),
      })),
    };
    inFlight.current = true;
    setSubmitting(true);
    try {
      const body = JSON.stringify(checkout);
      if (retry.current?.body !== body) retry.current = { key: crypto.randomUUID(), body };
      const order = await createOrder(checkout, retry.current.key);
      setCustomer(customerId);
      navigate(`/orders/${order.id}`);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Could not submit the order.');
    } finally {
      inFlight.current = false;
      setSubmitting(false);
    }
  }

  return (
    <>
      <Link className="back" to="/orders">Order history</Link>
      <header className="page-header"><div><h1>Create order</h1><p>Enter customer information and add items to submit a new order.</p></div></header>
      <form className="checkout-grid" onSubmit={submit}>
        <div className="form-stack">
          <fieldset className="panel form-panel" disabled={submitting}>
            <h2>Customer</h2>
            <div className="customer-grid">
              <CustomerField value={customerId} setValue={setCustomerId} />
              <label className="field">Currency
                <input value={currency} required maxLength={3} pattern="[A-Z]{3}" title="Enter a three-letter currency code"
                  onChange={event => setCurrency(event.target.value.toUpperCase())} />
              </label>
            </div>
          </fieldset>
          <fieldset className="panel form-panel" disabled={submitting}>
            <h2>Order items</h2>
            <div className="line-stack">
              {lines.map((line, index) => (
                <div className="line-item" key={line.id}>
                  <div className="line-heading"><h3>Item {index + 1}</h3>
                    {lines.length > 1 && <button className="icon-button" type="button" aria-label={`Remove item ${index + 1}`}
                      onClick={() => setLines(current => current.filter(item => item.id !== line.id))}>
                      <Trash2 size={17} aria-hidden="true" />
                    </button>}
                  </div>
                  <div className="line-grid">
                    <label className="field">Product name<input required maxLength={255} value={line.productName}
                      onChange={event => update(line.id, 'productName', event.target.value)} /></label>
                    <label className="field">SKU<input required maxLength={64} value={line.sku}
                      onChange={event => update(line.id, 'sku', event.target.value)} /></label>
                    <label className="field">Quantity<input type="number" min="1" max="2147483647" step="1" required value={line.quantity}
                      onChange={event => update(line.id, 'quantity', event.target.value)} /></label>
                    <label className="field">Unit price<input type="number" min="0" step="any" required value={line.unitPrice}
                      onChange={event => update(line.id, 'unitPrice', event.target.value)} /></label>
                  </div>
                  <details className="adjustments">
                    <summary>Discount and tax</summary>
                    <div className="adjustment-grid">
                      <label className="field">Discount<input type="number" min="0" step="any" placeholder="0.00" value={line.discountAmount}
                        onChange={event => update(line.id, 'discountAmount', event.target.value)} /></label>
                      <label className="field">Tax<input type="number" min="0" step="any" placeholder="0.00" value={line.taxAmount}
                        onChange={event => update(line.id, 'taxAmount', event.target.value)} /></label>
                    </div>
                  </details>
                </div>
              ))}
            </div>
            <button className="button secondary add-item" type="button"
              onClick={() => { const id = nextLineId.current++; setLines(current => [...current, blankLine(id)]); }}>
              <Plus size={16} aria-hidden="true" /> Add item
            </button>
          </fieldset>
        </div>
        <section className="panel summary checkout-summary">
          <h2>Order summary</h2>
          <label className="field shipping">Shipping<input type="number" min="0" step="any" placeholder="0.00"
            value={shipping} disabled={submitting} onChange={event => setShipping(event.target.value)} /></label>
          <dl>
            <div><dt>Subtotal</dt><dd>{money(subtotal, currency)}</dd></div>
            <div><dt>Discount</dt><dd>{money(-discount, currency)}</dd></div>
            <div><dt>Tax</dt><dd>{money(tax, currency)}</dd></div>
            <div><dt>Shipping</dt><dd>{money(Number(shipping), currency)}</dd></div>
            <div className="total"><dt>Estimated total</dt><dd>{money(subtotal - discount + tax + Number(shipping), currency)}</dd></div>
          </dl>
          {error && <ErrorState message={error} />}
          <button className="button primary submit" disabled={submitting} type="submit">
            <ShoppingBag size={17} aria-hidden="true" /> {submitting ? 'Submitting order…' : 'Submit order'}
          </button>
        </section>
      </form>
    </>
  );
}
