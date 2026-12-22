import { useCallback, useEffect, useState } from 'react';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { z } from 'zod';
import { Link } from 'react-router-dom';
import { ArrowDownLeft, CheckCircle2 } from 'lucide-react';
import { createTopup, fetchWallet } from '../api/wallet';
import { useIdempotentAction } from '../hooks/useIdempotentAction';
import { parseApiError, type ParsedApiError } from '../lib/errors';
import { formatInrFromPaise, parseRupeesToPaise } from '../lib/money';
import { formatIstDateTime } from '../lib/time';
import type { EntryResponse } from '../types/api';
import { ErrorAlert } from '../components/ErrorAlert';
import { Spinner } from '../components/Spinner';

const topupSchema = z.object({
  amountRupees: z
    .string()
    .trim()
    .min(1, 'Enter an amount in rupees')
    .refine(
      (val) => parseRupeesToPaise(val) !== null,
      'Enter an amount between ₹0.01 and ₹1,00,000.00 (up to 2 decimal places)',
    ),
});

type TopupFormValues = z.infer<typeof topupSchema>;

export function TopupPage() {
  const [balance, setBalance] = useState<number | null>(null);
  const [balanceError, setBalanceError] = useState<ParsedApiError | null>(null);
  const [apiError, setApiError] = useState<ParsedApiError | null>(null);
  const [createdEntry, setCreatedEntry] = useState<EntryResponse | null>(null);
  const idempotency = useIdempotentAction();

  const {
    register,
    handleSubmit,
    reset,
    watch,
    formState: { errors },
  } = useForm<TopupFormValues>({
    resolver: zodResolver(topupSchema),
    defaultValues: { amountRupees: '' },
  });

  const watchedAmount = watch('amountRupees');
  const parsedPreview = parseRupeesToPaise(watchedAmount || '');

  const loadBalance = useCallback(async () => {
    try {
      const res = await fetchWallet();
      setBalance(res.balance);
      setBalanceError(null);
    } catch (err) {
      setBalanceError(parseApiError(err));
    }
  }, []);

  useEffect(() => {
    void loadBalance();
  }, [loadBalance]);

  const onSubmit = async (values: TopupFormValues) => {
    const amountPaise = parseRupeesToPaise(values.amountRupees);
    if (amountPaise === null) {
      return;
    }
    setApiError(null);
    setCreatedEntry(null);
    const signature = `TOPUP:${amountPaise}`;

    try {
      const result = await idempotency.run(signature, (key) =>
        createTopup({ amount: amountPaise }, key),
      );
      if (result.skipped) {
        return;
      }
      setCreatedEntry(result.value);
      idempotency.resetKey();
      reset({ amountRupees: '' });
      await loadBalance();
    } catch (err) {
      const parsed = parseApiError(err);
      setApiError(parsed);
      // Keep the idempotency key on network/5xx errors so retrying reuses the exact same key.
      if (!parsed.isNetworkOrServerFailure) {
        idempotency.resetKey();
      }
    }
  };

  return (
    <div className="mx-auto max-w-xl space-y-6">
      <div>
        <h1 className="text-2xl font-semibold tracking-tight text-slate-900">Top Up Wallet</h1>
        <p className="mt-1 text-sm text-slate-600">
          Add prepaid funds to your business wallet. Retries reuse the same idempotency key.
        </p>
      </div>

      <div className="rounded-xl border border-slate-200 bg-white px-5 py-4 shadow-sm">
        <p className="text-xs font-medium uppercase tracking-wide text-slate-500">
          Current Balance
        </p>
        <p className="mt-1 tabular-nums text-2xl font-semibold text-slate-900">
          {balance !== null ? formatInrFromPaise(balance) : '—'}
        </p>
        {balanceError && (
          <div className="mt-3">
            <ErrorAlert message={balanceError.message} code={balanceError.code} />
          </div>
        )}
      </div>

      <div className="rounded-2xl border border-slate-200 bg-white p-6 shadow-sm">
        {apiError && (
          <div className="mb-5 space-y-2">
            <ErrorAlert message={apiError.message} code={apiError.code} />
            {apiError.isNetworkOrServerFailure && idempotency.currentKey && (
              <p className="font-mono text-[11px] text-slate-500">
                Retrying will reuse Idempotency-Key: {idempotency.currentKey}
              </p>
            )}
          </div>
        )}

        {createdEntry && (
          <div
            role="status"
            className="mb-5 rounded-xl border border-emerald-200 bg-emerald-50 p-4 text-sm text-emerald-900"
          >
            <div className="flex items-start gap-2.5">
              <CheckCircle2 className="mt-0.5 h-4 w-4 shrink-0 text-emerald-600" />
              <div className="min-w-0 flex-1">
                <p className="font-medium">
                  Added {formatInrFromPaise(createdEntry.amount)} to your wallet
                </p>
                <p className="mt-1 font-mono text-xs text-emerald-700">
                  Entry {createdEntry.id} · seq #{createdEntry.seq} ·{' '}
                  {formatIstDateTime(createdEntry.createdAt)}
                </p>
                <Link
                  to={`/entries/${encodeURIComponent(createdEntry.id)}`}
                  className="mt-2 inline-block text-xs font-medium underline"
                >
                  View audit details
                </Link>
              </div>
            </div>
          </div>
        )}

        <form onSubmit={handleSubmit(onSubmit)} noValidate className="space-y-4">
          <div>
            <label htmlFor="topup-amount" className="block text-sm font-medium text-slate-700">
              Amount (INR)
            </label>
            <div className="relative mt-1.5">
              <span
                className="pointer-events-none absolute inset-y-0 left-0 flex items-center pl-3.5 text-sm text-slate-500"
                aria-hidden="true"
              >
                ₹
              </span>
              <input
                id="topup-amount"
                type="text"
                inputMode="decimal"
                placeholder="1000.00"
                {...register('amountRupees')}
                className="block w-full rounded-lg border border-slate-300 bg-white py-2.5 pl-8 pr-3.5 tabular-nums text-sm text-slate-900 placeholder:text-slate-400"
                aria-invalid={errors.amountRupees ? 'true' : 'false'}
                aria-describedby={errors.amountRupees ? 'topup-amount-error' : 'topup-amount-help'}
              />
            </div>
            {errors.amountRupees ? (
              <p id="topup-amount-error" className="mt-1.5 text-xs text-rose-600">
                {errors.amountRupees.message}
              </p>
            ) : (
              <p id="topup-amount-help" className="mt-1.5 text-xs text-slate-500">
                Range: ₹0.01 to ₹1,00,000.00 (1 to 10,000,000 paise)
                {parsedPreview !== null && (
                  <span className="ml-2 font-mono text-slate-600">
                    = {parsedPreview.toLocaleString('en-IN')} paise
                  </span>
                )}
              </p>
            )}
          </div>

          <button
            type="submit"
            disabled={idempotency.isSubmitting}
            className="flex w-full items-center justify-center gap-2 rounded-lg bg-slate-900 px-4 py-2.5 text-sm font-medium text-white hover:bg-slate-800 disabled:opacity-60"
          >
            {idempotency.isSubmitting ? (
              <Spinner />
            ) : (
              <ArrowDownLeft className="h-4 w-4" aria-hidden="true" />
            )}
            {apiError?.isNetworkOrServerFailure ? 'Retry top-up' : 'Add funds'}
          </button>
        </form>
      </div>
    </div>
  );
}
