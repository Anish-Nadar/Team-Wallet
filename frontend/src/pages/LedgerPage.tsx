import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { RefreshCw, RotateCcw, ShieldAlert, ShieldCheck } from 'lucide-react';
import { fetchLedger, verifyLedger } from '../api/ledger';
import { parseApiError, type ParsedApiError } from '../lib/errors';
import { formatInrFromPaise } from '../lib/money';
import { formatIstDateTime, todayInIst } from '../lib/time';
import type { EntryResponse, LedgerEntryType, LedgerVerifyResponse } from '../types/api';
import { EntryTypeBadge, getEntryAmountStyle } from '../components/EntryTypeBadge';
import { ErrorAlert } from '../components/ErrorAlert';
import { Spinner } from '../components/Spinner';

export function LedgerPage() {
  const [day, setDay] = useState<string>(() => todayInIst());
  const [typeFilter, setTypeFilter] = useState<'ALL' | LedgerEntryType>('ALL');
  const [entries, setEntries] = useState<EntryResponse[]>([]);
  const [verification, setVerification] = useState<LedgerVerifyResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<ParsedApiError | null>(null);

  const loadDay = useCallback(async (targetDay: string) => {
    setLoading(true);
    setError(null);
    try {
      const [ledgerRes, verifyRes] = await Promise.all([
        fetchLedger(targetDay),
        verifyLedger(targetDay),
      ]);
      // Display newest first per assessment §5.3 (backend returns seq ascending).
      setEntries([...ledgerRes.entries].reverse());
      setVerification(verifyRes);
    } catch (err) {
      setError(parseApiError(err));
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadDay(day);
  }, [day, loadDay]);

  const filtered =
    typeFilter === 'ALL' ? entries : entries.filter((entry) => entry.type === typeFilter);

  return (
    <div className="space-y-6">
      <div className="flex flex-col gap-4 sm:flex-row sm:items-end sm:justify-between">
        <div>
          <h1 className="text-2xl font-semibold tracking-tight text-slate-900">Transactions</h1>
          <p className="mt-1 text-sm text-slate-600">
            Daily ledger entries in IST, ordered newest first.
          </p>
        </div>

        <div className="flex flex-wrap items-end gap-3">
          <div>
            <label htmlFor="ledger-day" className="block text-xs font-medium text-slate-600">
              IST Day
            </label>
            <input
              id="ledger-day"
              type="date"
              value={day}
              onChange={(e) => setDay(e.target.value || todayInIst())}
              className="mt-1 rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-slate-900"
            />
          </div>
          <div>
            <label htmlFor="ledger-type" className="block text-xs font-medium text-slate-600">
              Type
            </label>
            <select
              id="ledger-type"
              value={typeFilter}
              onChange={(e) => setTypeFilter(e.target.value as 'ALL' | LedgerEntryType)}
              className="mt-1 rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-slate-900"
            >
              <option value="ALL">All types</option>
              <option value="TOPUP">Top-ups</option>
              <option value="SPEND">Spends</option>
              <option value="REFUND">Refunds</option>
            </select>
          </div>
          <button
            type="button"
            onClick={() => void loadDay(day)}
            disabled={loading}
            className="inline-flex items-center gap-2 rounded-lg border border-slate-300 bg-white px-3.5 py-2 text-sm font-medium text-slate-700 hover:bg-slate-50 disabled:opacity-60"
          >
            <RefreshCw className={`h-4 w-4 ${loading ? 'animate-spin' : ''}`} aria-hidden="true" />
            Refresh
          </button>
        </div>
      </div>

      {/* Verification status pill */}
      {verification && (
        <div
          className={`flex flex-wrap items-center justify-between gap-3 rounded-xl border px-4 py-3 text-sm ${
            verification.ok
              ? 'border-emerald-200 bg-emerald-50 text-emerald-900'
              : 'border-rose-200 bg-rose-50 text-rose-900'
          }`}
        >
          <div className="flex items-center gap-2">
            {verification.ok ? (
              <ShieldCheck className="h-4 w-4 text-emerald-600" aria-hidden="true" />
            ) : (
              <ShieldAlert className="h-4 w-4 text-rose-600" aria-hidden="true" />
            )}
            <span className="font-medium">
              {verification.ok
                ? `Verified (${verification.count} ${
                    verification.count === 1 ? 'entry' : 'entries'
                  })`
                : `Broken at entry ${verification.firstBadEntryId}`}
            </span>
          </div>
          <Link
            to={`/verify?day=${encodeURIComponent(day)}`}
            className="text-xs font-medium underline"
          >
            Open verification report
          </Link>
        </div>
      )}

      {error && <ErrorAlert message={error.message} code={error.code} />}

      <div className="overflow-hidden rounded-2xl border border-slate-200 bg-white shadow-sm">
        {loading && entries.length === 0 ? (
          <div className="flex items-center justify-center gap-2 px-6 py-12 text-sm text-slate-500">
            <Spinner /> Loading ledger for {day}…
          </div>
        ) : filtered.length === 0 ? (
          <div className="px-6 py-12 text-center">
            <p className="text-sm font-medium text-slate-900">No entries found</p>
            <p className="mt-1 text-sm text-slate-500">
              {entries.length === 0
                ? `No wallet activity was recorded on ${day} (IST).`
                : 'No transactions match the selected type filter.'}
            </p>
          </div>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-left text-sm">
              <thead className="border-b border-slate-200 bg-slate-50 text-xs font-medium uppercase tracking-wide text-slate-500">
                <tr>
                  <th className="px-5 py-3">Seq</th>
                  <th className="px-5 py-3">Type</th>
                  <th className="px-5 py-3">Details</th>
                  <th className="px-5 py-3">Time (IST)</th>
                  <th className="px-5 py-3 text-right">Amount</th>
                  <th className="px-5 py-3 text-right">Actions</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {filtered.map((entry) => {
                  const style = getEntryAmountStyle(entry.type);
                  return (
                    <tr key={entry.id} className="hover:bg-slate-50/70">
                      <td className="whitespace-nowrap px-5 py-4 font-mono text-xs text-slate-500">
                        #{entry.seq}
                      </td>
                      <td className="whitespace-nowrap px-5 py-4">
                        <EntryTypeBadge type={entry.type} />
                      </td>
                      <td className="min-w-[180px] max-w-xs px-5 py-4">
                        <Link
                          to={`/entries/${encodeURIComponent(entry.id)}`}
                          className="block truncate font-mono text-xs text-indigo-600 hover:underline"
                          title={entry.id}
                        >
                          {entry.id}
                        </Link>
                        {entry.memo && (
                          <p className="mt-0.5 truncate text-xs text-slate-600" title={entry.memo}>
                            {entry.memo}
                          </p>
                        )}
                        {entry.refundOf && (
                          <p className="mt-0.5 truncate font-mono text-[11px] text-amber-700">
                            Refund of {entry.refundOf}
                          </p>
                        )}
                      </td>
                      <td className="whitespace-nowrap px-5 py-4 text-xs text-slate-600">
                        {formatIstDateTime(entry.createdAt)}
                      </td>
                      <td
                        className={`whitespace-nowrap px-5 py-4 text-right tabular-nums font-semibold ${style.amount}`}
                      >
                        {style.sign}
                        {formatInrFromPaise(entry.amount)}
                      </td>
                      <td className="whitespace-nowrap px-5 py-4 text-right">
                        <div className="flex items-center justify-end gap-2">
                          <Link
                            to={`/entries/${encodeURIComponent(entry.id)}`}
                            className="rounded-lg border border-slate-200 bg-white px-2.5 py-1 text-xs font-medium text-slate-700 hover:bg-slate-50"
                          >
                            Details
                          </Link>
                          {entry.type === 'SPEND' && (
                            <Link
                              to={`/refunds/${encodeURIComponent(entry.id)}`}
                              className="inline-flex items-center gap-1 rounded-lg border border-amber-200 bg-amber-50 px-2.5 py-1 text-xs font-medium text-amber-800 hover:bg-amber-100"
                            >
                              <RotateCcw className="h-3 w-3" aria-hidden="true" />
                              Refund
                            </Link>
                          )}
                        </div>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
      </div>
    </div>
  );
}
