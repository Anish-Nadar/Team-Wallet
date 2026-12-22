import { useCallback, useEffect, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { Check, Copy, RefreshCw, ShieldAlert, ShieldCheck } from 'lucide-react';
import { fetchLedger, verifyLedger } from '../api/ledger';
import { parseApiError, type ParsedApiError } from '../lib/errors';
import { formatInrFromPaise } from '../lib/money';
import { formatIstDateTime, todayInIst } from '../lib/time';
import type { EntryResponse, LedgerVerifyResponse } from '../types/api';
import { EntryTypeBadge } from '../components/EntryTypeBadge';
import { ErrorAlert } from '../components/ErrorAlert';
import { Spinner } from '../components/Spinner';

export function VerifyLedgerPage() {
  const [searchParams, setSearchParams] = useSearchParams();
  const day = searchParams.get('day') || todayInIst();
  const [verification, setVerification] = useState<LedgerVerifyResponse | null>(null);
  const [entries, setEntries] = useState<EntryResponse[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<ParsedApiError | null>(null);
  const [copied, setCopied] = useState(false);

  const runVerification = useCallback(async (targetDay: string) => {
    setLoading(true);
    setError(null);
    try {
      const [verifyRes, ledgerRes] = await Promise.all([
        verifyLedger(targetDay),
        fetchLedger(targetDay),
      ]);
      setVerification(verifyRes);
      setEntries(ledgerRes.entries);
    } catch (err) {
      setError(parseApiError(err));
      setVerification(null);
      setEntries([]);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void runVerification(day);
  }, [day, runVerification]);

  const handleDayChange = (nextDay: string) => {
    const safeDay = nextDay || todayInIst();
    setSearchParams({ day: safeDay }, { replace: true });
  };

  const copyLastDigest = async () => {
    if (!verification) return;
    try {
      await navigator.clipboard.writeText(verification.lastDigest);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 1500);
    } catch {
      // Clipboard unavailable
    }
  };

  return (
    <div className="space-y-6">
      <div className="flex flex-col gap-4 sm:flex-row sm:items-end sm:justify-between">
        <div>
          <h1 className="text-2xl font-semibold tracking-tight text-slate-900">
            Ledger Verification
          </h1>
          <p className="mt-1 text-sm text-slate-600">
            Recomputes every SHA-256 digest in the selected IST day from stored ledger records.
          </p>
        </div>

        <div className="flex flex-wrap items-end gap-3">
          <div>
            <label htmlFor="verify-day" className="block text-xs font-medium text-slate-600">
              IST Day
            </label>
            <input
              id="verify-day"
              type="date"
              value={day}
              onChange={(e) => handleDayChange(e.target.value)}
              className="mt-1 rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-slate-900"
            />
          </div>
          <button
            type="button"
            onClick={() => void runVerification(day)}
            disabled={loading}
            className="inline-flex items-center gap-2 rounded-lg bg-slate-900 px-4 py-2 text-sm font-medium text-white hover:bg-slate-800 disabled:opacity-60"
          >
            <RefreshCw className={`h-4 w-4 ${loading ? 'animate-spin' : ''}`} aria-hidden="true" />
            Re-verify
          </button>
        </div>
      </div>

      {error && <ErrorAlert message={error.message} code={error.code} />}

      {loading ? (
        <div className="flex items-center justify-center gap-2 rounded-2xl border border-slate-200 bg-white px-6 py-12 text-sm text-slate-500">
          <Spinner /> Verifying SHA-256 digest chain for {day}…
        </div>
      ) : verification ? (
        <>
          <div
            className={`rounded-2xl border p-6 shadow-sm ${
              verification.ok
                ? 'border-emerald-200 bg-emerald-50/70'
                : 'border-rose-200 bg-rose-50/70'
            }`}
          >
            <div className="flex items-start gap-4">
              <div
                className={`flex h-12 w-12 shrink-0 items-center justify-center rounded-xl ${
                  verification.ok
                    ? 'bg-emerald-100 text-emerald-700'
                    : 'bg-rose-100 text-rose-700'
                }`}
              >
                {verification.ok ? (
                  <ShieldCheck className="h-6 w-6" aria-hidden="true" />
                ) : (
                  <ShieldAlert className="h-6 w-6" aria-hidden="true" />
                )}
              </div>
              <div className="min-w-0 flex-1">
                <h2
                  className={`text-xl font-semibold ${
                    verification.ok ? 'text-emerald-900' : 'text-rose-900'
                  }`}
                >
                  {verification.ok
                    ? 'Verified'
                    : `Broken at entry ${verification.firstBadEntryId}`}
                </h2>
                <p
                  className={`mt-1 text-sm ${
                    verification.ok ? 'text-emerald-800' : 'text-rose-800'
                  }`}
                >
                  {verification.ok
                    ? verification.count === 0
                      ? `No entries recorded on ${verification.day}. Last digest matches the day's genesis digest.`
                      : `All ${verification.count} entries on ${verification.day} match their expected sequence numbers, previous digests, and SHA-256 hashes.`
                    : `Chain verification failed on ${verification.day}. Inspect entry ${verification.firstBadEntryId} below.`}
                </p>
              </div>
            </div>

            <dl className="mt-6 grid gap-4 sm:grid-cols-3">
              <div className="rounded-xl bg-white/80 p-4 ring-1 ring-inset ring-slate-200/70">
                <dt className="text-xs font-medium uppercase tracking-wide text-slate-500">Day</dt>
                <dd className="mt-1 font-mono text-sm font-semibold text-slate-900">
                  {verification.day}
                </dd>
              </div>
              <div className="rounded-xl bg-white/80 p-4 ring-1 ring-inset ring-slate-200/70">
                <dt className="text-xs font-medium uppercase tracking-wide text-slate-500">
                  Entries Checked
                </dt>
                <dd className="mt-1 tabular-nums text-sm font-semibold text-slate-900">
                  {verification.count}
                </dd>
              </div>
              <div className="rounded-xl bg-white/80 p-4 ring-1 ring-inset ring-slate-200/70">
                <dt className="text-xs font-medium uppercase tracking-wide text-slate-500">
                  First Bad Entry
                </dt>
                <dd className="mt-1 truncate font-mono text-sm font-semibold text-slate-900">
                  {verification.firstBadEntryId ?? 'None'}
                </dd>
              </div>
            </dl>

            <div className="mt-4 rounded-xl bg-white/80 p-4 ring-1 ring-inset ring-slate-200/70">
              <div className="flex items-center justify-between gap-2">
                <p className="text-xs font-medium uppercase tracking-wide text-slate-500">
                  Last Digest (SHA-256)
                </p>
                <button
                  type="button"
                  onClick={() => void copyLastDigest()}
                  className="inline-flex items-center gap-1 rounded px-2 py-1 text-xs font-medium text-slate-600 hover:bg-slate-100"
                >
                  {copied ? (
                    <Check className="h-3.5 w-3.5 text-emerald-600" />
                  ) : (
                    <Copy className="h-3.5 w-3.5" />
                  )}
                  {copied ? 'Copied' : 'Copy'}
                </button>
              </div>
              <p className="mt-1.5 break-all font-mono text-xs text-slate-800">
                {verification.lastDigest}
              </p>
            </div>
          </div>

          <section className="overflow-hidden rounded-2xl border border-slate-200 bg-white shadow-sm">
            <div className="border-b border-slate-200 px-6 py-4">
              <h3 className="text-base font-semibold text-slate-900">
                Digest Chain ({entries.length} {entries.length === 1 ? 'entry' : 'entries'}, seq
                ascending)
              </h3>
            </div>
            {entries.length === 0 ? (
              <p className="px-6 py-10 text-center text-sm text-slate-500">
                No entries exist for {day}. The genesis digest above anchors this day&apos;s chain.
              </p>
            ) : (
              <ol className="divide-y divide-slate-100">
                {entries.map((entry) => {
                  const isBad = verification.firstBadEntryId === entry.id;
                  return (
                    <li
                      key={entry.id}
                      className={`px-6 py-4 ${isBad ? 'bg-rose-50/80' : ''}`}
                    >
                      <div className="flex flex-wrap items-center justify-between gap-2">
                        <div className="flex flex-wrap items-center gap-2">
                          <span className="font-mono text-xs font-semibold text-slate-700">
                            seq #{entry.seq}
                          </span>
                          <EntryTypeBadge type={entry.type} />
                          <Link
                            to={`/entries/${encodeURIComponent(entry.id)}`}
                            className="min-w-0 break-all font-mono text-xs text-indigo-600 hover:underline"
                          >
                            {entry.id}
                          </Link>
                          {isBad && (
                            <span className="rounded-full bg-rose-600 px-2 py-0.5 text-[11px] font-medium text-white">
                              First mismatch
                            </span>
                          )}
                        </div>
                        <div className="text-right">
                          <span className="tabular-nums text-sm font-semibold text-slate-900">
                            {formatInrFromPaise(entry.amount)}
                          </span>
                          <p className="text-[11px] text-slate-500">
                            {formatIstDateTime(entry.createdAt)}
                          </p>
                        </div>
                      </div>
                      <div className="mt-2 grid gap-2 text-[11px] font-mono sm:grid-cols-2">
                        <div className="rounded bg-slate-50 px-2.5 py-1.5 text-slate-600">
                          <span className="font-sans font-medium text-slate-500">prev: </span>
                          <span className="break-all">{entry.previousDigest}</span>
                        </div>
                        <div className="rounded bg-slate-50 px-2.5 py-1.5 text-slate-600">
                          <span className="font-sans font-medium text-slate-500">hash: </span>
                          <span className="break-all">{entry.digest}</span>
                        </div>
                      </div>
                    </li>
                  );
                })}
              </ol>
            )}
          </section>
        </>
      ) : null}
    </div>
  );
}
