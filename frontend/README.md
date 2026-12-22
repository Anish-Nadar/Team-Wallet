# Legatio Team Wallet — Frontend

Separate React + TypeScript + Vite + Tailwind CSS frontend for the Legatio Team Wallet Spring Boot API.

## Stack

- React 18, TypeScript, Vite 6
- React Router v6
- Tailwind CSS v3
- Axios (centralized client with JWT Bearer interceptor and 401 session expiry handling)
- React Hook Form + Zod
- Lucide React

## Local Development

1. Start the Spring Boot backend on `http://127.0.0.1:8080` with PostgreSQL running.
2. Install dependencies and start the Vite dev server (proxies `/api` and `/health` same-origin):

```bash
npm install
npm run dev
```

Open `http://localhost:5173`.

## Environment Variables

Copy `.env.example` if needed:

- `VITE_API_BASE_URL`: Leave empty in local development to use Vite's same-origin proxy. In production, set to your deployed backend base URL (note: cross-origin requests require CORS enabled on the backend or a same-origin reverse proxy).
- `VITE_DEV_PROXY_TARGET`: Backend dev server URL used by Vite proxy (default `http://127.0.0.1:8080`).

## Build

```bash
npm run build
npm run preview
```

## Key Implementation Details

- **Token storage**: JWT is stored in `sessionStorage` (`legatio_wallet_token`), never logged, and cleared immediately on logout or `401`.
- **Clean tenant switching**: `ProtectedRoute` keys the authenticated outlet by `businessId`, forcing a clean remount on account switch.
- **Exact paise arithmetic**: Rupee inputs are parsed via string/`BigInt` arithmetic to whole integer paise (`1..10,000,000`) and displayed in Indian currency format (`₹1,00,000.00`).
- **Idempotency**: `useIdempotentAction` generates one `Idempotency-Key` per logical action, guards double-clicks synchronously, and reuses the same key on retries after network/5xx errors.
- **Timezone**: Transaction day picker defaults to today in IST (`Asia/Kolkata`) and all entry timestamps display in IST (with exact UTC ISO-8601 shown on entry detail pages).
