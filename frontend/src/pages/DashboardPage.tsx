import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  ArrowDownLeft,
  ArrowRight,
  ArrowUpRight,
  RefreshCw,
  ShieldAlert,
  ShieldCheck,
  Wallet,
} from 'lucide-react';
import { fetchWallet } from '../api/wallet';
import { fetchLedger, verifyLedger } from '../api/ledger';
import { useAuth } from '../context/AuthContext';
import { parseApiError, type ParsedApiError } from '../lib/errors';
import { formatInrFromPaise } from '../lib/money';
import { formatIstDateTime, todayInIst } from '../lib/time';
import type { EntryResponse, LedgerVerifyResponse } from '../types/api';
import { EntryTypeBadge, getEntryAmountStyle } from '../components/EntryTypeBadge';
import { ErrorAlert } from '../components/ErrorAlert';
import { Spinner } from '../components/Spinner';

export function DashboardPage() {
  const { session } = useAuth();
  const [balance, setBalance] = useState<number | null>(null);
  const [entries, setEntries] = useState<EntryResponse[]>([]);
  const [verification, setVerification] = useState<LedgerVerifyResponse | null>(null);
  const [day, setDay] = useState<string>(() => todayInIst());
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<ParsedApiError | null>(null);

  const loadData = useCallback(async () => {
    setLoading(true);
    setError(null);
    const today = todayInIst();
    setDay(today);
    try {
      const [walletRes, ledgerRes, verifyRes] = await Promise.all([
        fetchWallet(),
        fetchLedger(today),
        verifyLedger(today),
      ]);
      setBalance(walletRes.balance);
      setEntries([...ledgerRes.entries].reverse());
      setVerification(verifyRes);
    } catch (err) {
      setError(parseApiError(err));
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadData();
  }, [loadData]);

  const totals = entries.reduce(
    (acc, entry) => {
      if (entry.type === 'TOPUP') acc.topups += entry.amount;
      if (entry.type === 'SPEND') acc.spends += entry.amount;
      if (entry.type === 'REFUND') acc.refunds += entry.amount;
      return acc;
    },
    { topups: 0, spends: 0, refunds: 0 },
  );

  return (
    <div className="space-y-6">
      <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
        <div>
          <h1 className="text-2xl font-semibold tracking-tight text-slate-900">Dashboard</h1>
          <p className="mt-1 text-sm text-slate-600">
            Live wallet balance and today&apos;s IST ledger ({day}).
          </p>
        </div>
        <button
          type="button"
          onClick={() => void loadData()}
          disabled={loading}
          className="inline-flex items-center justify-center gap-2 self-start rounded-lg border border-slate-300 bg-white px-3.5 py-2 text-sm font-medium text-slate-700 hover:bg-slate-50 disabled:opacity-60"
        >
          <RefreshCw className={`h-4 w-4 ${loading ? 'animate-spin' : ''}`} aria-hidden="true" />
          Refresh
        </button>
      </div>

      {error && <ErrorAlert message={error.message} code={error.code} />}

      {/* Balance hero card */}
      <div className="grid gap-4 lg:grid-cols-3">
        <div className="rounded-2xl bg-slate-900 p-6 text-white shadow-sm lg:col-span-2">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div className="flex items-center gap-2 text-slate-300">
              <Wallet className="h-4 w-4 shrink-0" aria-hidden="true" />
              <span className="text-sm font-medium">Available Balance</span>
            </div>
            <span className="max-w-full truncate rounded-full bg-slate-800 px-2.5 py-1 font-mono text-[11px] text-slate-300">
              {session?.businessId}
            </span>
          </div>

          <div className="mt-4">
            {loading && balance === null ? (
              <div className="flex items-center gap-2 text-slate-400">
                <Spinner className="h-5 w-5" />
                <span className="text-sm">Loading balance…</span>
              </div>
            ) : (
              <p className="tabular-nums text-3xl font-semibold tracking-tight sm:text-4xl">
                {balance !== null ? formatInrFromPaise(balance) : '—'}
              </p>
            )}
            <p className="mt-1 text-xs text-slate-400">
              Computed from append-only ledger entries ({balance ?? 0} paise)
            </p>
          </div>

          <div className="mt-6 flex flex-wrap gap-3">
            <Link
              to="/topup"
              className="inline-flex items-center gap-2 rounded-lg bg-indigo-600 px-4 py-2 text-sm font-medium text-white hover:bg-indigo-500"
            >
              <ArrowDownLeft className="h-4 w-4" aria-hidden="true" />
              Top up
            </Link>
            <Link
              to="/spend"
              className="inline-flex items-center gap-2 rounded-lg bg-white/10 px-4 py-2 text-sm font-medium text-white hover:bg-white/20"
            >
              <ArrowUpRight className="h-4 w-4" aria-hidden="true" />
              Spend
            </Link>
            <Link
              to="/verify"
              className="inline-flex items-center gap-2 rounded-lg border border-slate-700 px-4 py-2 text-sm font-medium text-slate-200 hover:bg-slate-800"
            >
              <ShieldCheck className="h-4 w-4" aria-hidden="true" />
              Verify ledger
            </Link>
          </div>
        </div>

        {/* Today's audit status */}
        <div className="flex flex-col justify-between rounded-2xl border border-slate-200 bg-white p-6 shadow-sm">
          <div>
            <p className="text-sm font-medium text-slate-500">Ledger Integrity ({day})</p>
            {loading && !verification ? (
              <div className="mt-4 flex items-center gap-2 text-sm text-slate-500">
                <Spinner /> Checking digest chain…
              </div>
            ) : verification?.ok ? (
              <div className="mt-3 flex items-start gap-3">
                <div className="flex h-10 w-10 shrink-0 items-center justify-center rounded-xl bg-emerald-50 text-emerald-600">
                  <ShieldCheck className="h-5 w-5" aria-hidden="true" />
                </div>
                <div>
                  <p className="text-lg font-semibold text-emerald-700">Verified</p>
                  <p className="mt-0.5 text-xs text-slate-600">
                    {verification.count} {verification.count === 1 ? 'entry' : 'entries'} checked
                    against SHA-256 chain.
                  </p>
                </div>
              </div>
            ) : verification ? (
              <div className="mt-3 flex items-start gap-3">
                <div className="flex h-10 w-10 shrink-0 items-center justify-center rounded-xl bg-rose-50 text-rose-600">
                  <ShieldAlert className="h-5 w-5" aria-hidden="true" />
                </div>
                <div className="min-w-0">
                  <p className="text-lg font-semibold text-rose-700">Tampering detected</p>
                  <p className="mt-0.5 break-all font-mono text-xs text-rose-700">
                    Broken at entry {verification.firstBadEntryId}
                  </p>
                </div>
              </div>
            ) : (
              <p className="mt-3 text-sm text-slate-500">Unavailable</p>
            )}
          </div>

          <Link
            to="/verify"
            className="mt-5 inline-flex items-center gap-1.5 text-sm font-medium text-indigo-600 hover:text-indigo-700"
          >
            Inspect audit chain
            <ArrowRight className="h-4 w-4" aria-hidden="true" />
          </Link>
        </div>
      </div>

      {/* Today's metrics */}
      <div className="grid gap-4 sm:grid-cols-3">
        <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
          <p className="text-xs font-medium uppercase tracking-wide text-slate-500">
            Today&apos;s Top-ups
          </p>
          <p className="mt-2 tabular-nums text-xl font-semibold text-emerald-700">
            {formatInrFromPaise(totals.topups)}
          </p>
        </div>
        <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
          <p className="text-xs font-medium uppercase tracking-wide text-slate-500">
            Today&apos;s Spends
          </p>
          <p className="mt-2 tabular-nums text-xl font-semibold text-slate-900">
            {formatInrFromPaise(totals.spends)}
          </p>
        </div>
        <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
          <p className="text-xs font-medium uppercase tracking-wide text-slate-500">
            Today&apos;s Refunds
          </p>
          <p className="mt-2 tabular-nums text-xl font-semibold text-amber-700">
            {formatInrFromPaise(totals.refunds)}
          </p>
        </div>
      </div>

      {/* Recent transactions */}
      <section className="rounded-2xl border border-slate-200 bg-white shadow-sm">
        <div className="flex items-center justify-between border-b border-slate-200 px-6 py-4">
          <h2 className="text-base font-semibold text-slate-900">Recent Transactions ({day})</h2>
          <Link
            to="/ledger"
            className="text-sm font-medium text-indigo-600 hover:text-indigo-700"
          >
            View all
          </Link>
        </div>

        {loading && entries.length === 0 ? (
          <div className="flex items-center justify-center gap-2 px-6 py-12 text-sm text-slate-500">
            <Spinner /> Loading transactions…
          </div>
        ) : entries.length === 0 ? (
          <div className="px-6 py-12 text-center">
            <p className="text-sm font-medium text-slate-900">No transactions today</p>
            <p className="mt-1 text-sm text-slate-500">
              Start by topping up your business wallet.
            </p>
            <Link
              to="/topup"
              className="mt-4 inline-flex items-center gap-2 rounded-lg bg-slate-900 px-4 py-2 text-sm font-medium text-white hover:bg-slate-800"
            >
              <ArrowDownLeft className="h-4 w-4" aria-hidden="true" />
              Add funds
            </Link>
          </div>
        ) : (
          <ul className="divide-y divide-slate-100">
            {entries.slice(0, 5).map((entry) => {
              const style = getEntryAmountStyle(entry.type);
              return (
                <li key={entry.id}>
                  <Link
                    to={`/entries/${encodeURIComponent(entry.id)}`}
                    className="flex items-center justify-between gap-4 px-6 py-4 hover:bg-slate-50"
                  >
                    <div className="min-w-0">
                      <div className="flex flex-wrap items-center gap-2">
                        <EntryTypeBadge type={entry.type} />
                        <span className="font-mono text-xs text-slate-500">#{entry.seq}</span>
                        {entry.memo && (
                          <span className="truncate text-sm text-slate-700">{entry.memo}</span>
                        )}
                      </div>
                      <p className="mt-1 text-xs text-slate-500">
                        {formatIstDateTime(entry.createdAt)}
                      </p>
                    </div>
                    <p className={`shrink-0 tabular-nums text-sm font-semibold ${style.amount}`}>
                      {style.sign}
                      {formatInrFromPaise(entry.amount)}
                    </p>
                  </Link>
                </li>
              );
            })}
          </ul>
        )}
      </section>
    </div>
  );
}
