# Frontend

React and TypeScript frontend for creating orders, browsing customer order
history, and checking order details.

## Run locally

Start the Order Service with its migrated PostgreSQL database and an active
customer. See the [Order Service setup](../backend/services/order-service/README.md).
From this directory, using Node.js 22.12 or later and pnpm 11:

```powershell
pnpm install --frozen-lockfile
pnpm dev
```

Open the local URL printed by Vite. Use the customer's UUID to load history or
submit an order. The app remembers the last customer ID in this browser.

Copy `.env.example` to `.env.local` if the local Order Service runs on a
different address. Vite forwards `/api` to `http://localhost:8081` by default.
For production, run `pnpm build`, serve `dist/` with SPA fallback to `index.html`,
and route `/api` to the Order Service. A separate API origin can be configured
at build time with `VITE_API_BASE_URL` and requires server-side CORS.

The Order Service remains authoritative for order validation, totals, and
status. Configure authentication and customer authorization at the API
boundary before exposing it publicly.
