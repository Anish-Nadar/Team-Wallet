import { useCallback, useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { ArrowLeft, Copy, Check, RotateCcw } from 'lucide-react';
import { fetchEntry } from '../api/ledger';
import { parseApiError, type ParsedApiError } from '../lib/errors';
import { formatInrFromPaise } from '../lib/money';
import { formatIstDateTime } from '../lib/time';
import type { EntryResponse } from '../types/api';
import { EntryTypeBadge, getEntryAmountStyle } from '../components/EntryTypeBadge';
import { ErrorAlert } from '../components/ErrorAlert';
import { Spinner } from '../components/Spinner';

export function EntryDetailPage() {
  const { id } = useParams<{ id: string }>();
  const [entry, setEntry] = useState<EntryResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<ParsedApiError | null>(null);
  const [copiedField, setCopiedField] = useState<string | null>(null);

  const loadEntry = useCallback(async (entryId: string) => {
    setLoading(true);
    setError(null);
    setEntry(null);
    setCopiedField(null);
    try {
      const res = await fetchEntry(entryId);
      setEntry(res);
    } catch (err) {
      setError(parseApiError(err));
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    if (id) {
      void loadEntry(id);
    }
  }, [id, loadEntry]);

  const copyValue = async (label: string, value: string) => {
    try {
      await navigator.clipboard.writeText(value);
      setCopiedField(label);
      window.setTimeout(() => setCopiedField(null), 1500);
    } catch {
      // Clipboard unavailable in some environments
    }
  };

  return (
    <div className="mx-auto max-w-2xl space-y-6">
      <Link
        to="/ledger"
        className="inline-flex items-center gap-1.5 text-sm font-medium text-slate-600 hover:text-slate-900"
      >
        <ArrowLeft className="h-4 w-4" aria-hidden="true" />
        Back to transactions
      </Link>

      {loading ? (
        <div className="flex items-center justify-center gap-2 rounded-2xl border border-slate-200 bg-white px-6 py-12 text-sm text-slate-500">
          <Spinner /> Loading entry…
        </div>
      ) : error ? (
        <ErrorAlert message={error.message} code={error.code} />
      ) : entry ? (
        <div className="rounded-2xl border border-slate-200 bg-white p-6 shadow-sm">
          <div className="flex flex-wrap items-start justify-between gap-4 border-b border-slate-100 pb-5">
            <div>
              <div className="flex items-center gap-2">
                <EntryTypeBadge type={entry.type} />
                <span className="font-mono text-xs text-slate-500">
                  {entry.day} · seq #{entry.seq}
                </span>
              </div>
              <p
                className={`mt-3 tabular-nums text-3xl font-semibold ${
                  getEntryAmountStyle(entry.type).amount
                }`}
              >
                {getEntryAmountStyle(entry.type).sign}
                {formatInrFromPaise(entry.amount)}
              </p>
              <p className="mt-1 text-xs text-slate-500">
                {entry.amount.toLocaleString('en-IN')} paise
              </p>
            </div>

            {entry.type === 'SPEND' && (
              <Link
                to={`/refunds/${encodeURIComponent(entry.id)}`}
                className="inline-flex items-center gap-2 rounded-lg bg-amber-700 px-4 py-2 text-sm font-medium text-white hover:bg-amber-800"
              >
                <RotateCcw className="h-4 w-4" aria-hidden="true" />
                Issue refund
              </Link>
            )}
          </div>

          <dl className="mt-5 divide-y divide-slate-100 text-sm">
            {[
              { label: 'Entry ID', value: entry.id, mono: true, copyable: true },
              { label: 'Timestamp (IST)', value: formatIstDateTime(entry.createdAt) },
              { label: 'Timestamp (UTC)', value: entry.createdAt, mono: true },
              { label: 'IST Day', value: entry.day, mono: true },
              { label: 'Daily Sequence', value: String(entry.seq), mono: true },
              { label: 'Memo', value: entry.memo ?? '—' },
            ].map((row) => (
              <div key={row.label} className="flex items-start justify-between gap-4 py-3">
                <dt className="shrink-0 text-slate-500">{row.label}</dt>
                <dd className="flex min-w-0 items-center gap-2 text-right font-medium text-slate-900">
                  <span className={`break-all ${row.mono ? 'font-mono text-xs' : ''}`}>
                    {row.value}
                  </span>
                  {row.copyable && (
                    <button
                      type="button"
                      onClick={() => void copyValue(row.label, row.value)}
                      aria-label={`Copy ${row.label}`}
                      className="rounded p-1 text-slate-500 hover:bg-slate-100 hover:text-slate-700"
                    >
                      {copiedField === row.label ? (
                        <Check className="h-3.5 w-3.5 text-emerald-600" />
                      ) : (
                        <Copy className="h-3.5 w-3.5" />
                      )}
                    </button>
                  )}
                </dd>
              </div>
            ))}

            {entry.refundOf && (
              <div className="flex items-start justify-between gap-4 py-3">
                <dt className="shrink-0 text-slate-500">Refund of Spend</dt>
                <dd className="text-right">
                  <Link
                    to={`/entries/${encodeURIComponent(entry.refundOf)}`}
                    className="break-all font-mono text-xs font-medium text-indigo-600 hover:underline"
                  >
                    {entry.refundOf}
                  </Link>
                </dd>
              </div>
            )}

            <div className="py-3">
              <div className="flex items-center justify-between">
                <dt className="text-slate-500">Previous Digest (SHA-256)</dt>
                <button
                  type="button"
                  onClick={() => void copyValue('previousDigest', entry.previousDigest)}
                  aria-label="Copy previous digest"
                  className="inline-flex items-center gap-1 rounded px-1.5 py-0.5 text-xs text-slate-500 hover:bg-slate-100"
                >
                  {copiedField === 'previousDigest' ? (
                    <Check className="h-3 w-3 text-emerald-600" />
                  ) : (
                    <Copy className="h-3 w-3" />
                  )}
                  Copy
                </button>
              </div>
              <dd className="mt-1.5 break-all rounded-lg bg-slate-50 px-3 py-2 font-mono text-xs text-slate-700">
                {entry.previousDigest}
              </dd>
            </div>

            <div className="py-3">
              <div className="flex items-center justify-between">
                <dt className="text-slate-500">Entry Digest (SHA-256)</dt>
                <button
                  type="button"
                  onClick={() => void copyValue('digest', entry.digest)}
                  aria-label="Copy entry digest"
                  className="inline-flex items-center gap-1 rounded px-1.5 py-0.5 text-xs text-slate-500 hover:bg-slate-100"
                >
                  {copiedField === 'digest' ? (
                    <Check className="h-3 w-3 text-emerald-600" />
                  ) : (
                    <Copy className="h-3 w-3" />
                  )}
                  Copy
                </button>
              </div>
              <dd className="mt-1.5 break-all rounded-lg bg-slate-50 px-3 py-2 font-mono text-xs text-slate-700">
                {entry.digest}
              </dd>
            </div>
          </dl>
        </div>
      ) : null}
    </div>
  );
}
