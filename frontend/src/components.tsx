import { AlertCircle, ClipboardList, LoaderCircle, Package, Plus } from 'lucide-react';
import { createContext, useContext, useState, type ReactNode } from 'react';
import { NavLink, Outlet } from 'react-router';
import type { OrderStatus } from './api';
import { uuidPattern } from './format';

const CustomerContext = createContext({ customer: '', setCustomer: (_value: string) => {} });

export function useCustomer() {
  return useContext(CustomerContext);
}

export function Layout() {
  const [customer, setValue] = useState(() => localStorage.getItem('retail-customer') ?? '');
  function setCustomer(value: string) {
    localStorage.setItem('retail-customer', value);
    setValue(value);
  }

  return (
    <CustomerContext.Provider value={{ customer, setCustomer }}>
      <div className="shell">
        <aside className="sidebar">
          <NavLink to="/orders" className="brand">
            <span className="brand-icon"><Package size={22} aria-hidden="true" /></span>
            <span>Retail Platform</span>
          </NavLink>
          <nav aria-label="Orders">
            <NavLink to="/orders"><ClipboardList size={19} aria-hidden="true" /> Order history</NavLink>
            <NavLink to="/new-order"><Plus size={20} aria-hidden="true" /> Create order</NavLink>
          </nav>
        </aside>
        <main className="main"><Outlet /></main>
      </div>
    </CustomerContext.Provider>
  );
}

const statuses: Record<OrderStatus, string> = {
  PENDING_PAYMENT: 'Pending payment',
  CONFIRMED: 'Confirmed',
  CANCELLED: 'Cancelled',
  FAILED: 'Failed',
  FULFILLED: 'Fulfilled',
};

export function Status({ status }: { status: OrderStatus }) {
  return <span className={'status status-' + status.toLowerCase()}>{statuses[status] ?? status}</span>;
}

export function CustomerField({ value, setValue }: { value: string; setValue: (value: string) => void }) {
  return (
    <label className="field">
      Customer ID
      <input required pattern={uuidPattern} title="Enter the customer's UUID" value={value}
        placeholder="e.g. 4f85e0da-40a6-4a72-aa50-71a499d3c990"
        spellCheck={false} autoComplete="off" onChange={event => setValue(event.target.value)} />
    </label>
  );
}

export function EmptyState({ title, children }: { title: string; children: ReactNode }) {
  return (
    <div className="panel state">
      <span className="state-icon"><ClipboardList size={25} aria-hidden="true" /></span>
      <h2>{title}</h2>
      <div>{children}</div>
    </div>
  );
}

export function Loading({ children }: { children: ReactNode }) {
  return <div className="panel state" role="status"><LoaderCircle className="spinner" aria-hidden="true" /> {children}</div>;
}

export function ErrorState({ message, retry }: { message: string; retry?: () => void }) {
  return (
    <div className="error" role="alert">
      <AlertCircle size={20} aria-hidden="true" /> <span>{message}</span>
      {retry && <button type="button" className="button secondary" onClick={retry}>Try again</button>}
    </div>
  );
}
