import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { BrowserRouter, Link, Navigate, Route, Routes } from 'react-router';
import { EmptyState, Layout } from './components';
import { HistoryPage } from './pages/HistoryPage';
import { NewOrderPage } from './pages/NewOrderPage';
import { OrderDetailsPage } from './pages/OrderDetailsPage';
import './styles.css';

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <BrowserRouter>
      <Routes>
        <Route element={<Layout />}>
          <Route index element={<Navigate to="/orders" replace />} />
          <Route path="orders" element={<HistoryPage />} />
          <Route path="orders/:id" element={<OrderDetailsPage />} />
          <Route path="new-order" element={<NewOrderPage />} />
          <Route path="*" element={<EmptyState title="Page not found"><Link to="/orders">Go to order history</Link></EmptyState>} />
        </Route>
      </Routes>
    </BrowserRouter>
  </StrictMode>,
);
