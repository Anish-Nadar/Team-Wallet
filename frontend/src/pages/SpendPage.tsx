import { useCallback, useEffect, useState } from 'react';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { z } from 'zod';
import { Link } from 'react-router-dom';
import { ArrowUpRight, CheckCircle2 } from 'lucide-react';
import { createSpend, fetchWallet } from '../api/wallet';
import { useIdempotentAction } from '../hooks/useIdempotentAction';
import { parseApiError, type ParsedApiError } from '../lib/errors';
import { formatInrFromPaise, MAX_MEMO_LENGTH, parseRupeesToPaise } from '../lib/money';
import { formatIstDateTime } from '../lib/time';
import type { EntryResponse } from '../types/api';
import { ConfirmModal } from '../components/ConfirmModal';
import { ErrorAlert } from '../components/ErrorAlert';
import { Spinner } from '../components/Spinner';

const spendSchema = z.object({
  amountRupees: z
    .string()
    .trim()
    .min(1, 'Enter an amount in rupees')
    .refine(
      (val) => parseRupeesToPaise(val) !== null,
      'Enter an amount between ₹0.01 and ₹1,00,000.00 (up to 2 decimal places)',
    ),
  memo: z.string().max(MAX_MEMO_LENGTH, `Memo must be at most ${MAX_MEMO_LENGTH} characters`),
});

type SpendFormValues = z.infer<typeof spendSchema>;

interface PendingSpend {
  amountPaise: number;
  memo: string | null;
  signature: string;
  idempotencyKey: string;
}

export function SpendPage() {
  const [balance, setBalance] = useState<number | null>(null);
  const [apiError, setApiError] = useState<ParsedApiError | null>(null);
  const [createdEntry, setCreatedEntry] = useState<EntryResponse | null>(null);
  const [pendingConfirm, setPendingConfirm] = useState<PendingSpend | null>(null);
  const idempotency = useIdempotentAction();

  const {
    register,
    handleSubmit,
    reset,
    watch,
    formState: { errors },
  } = useForm<SpendFormValues>({
    resolver: zodResolver(spendSchema),
    defaultValues: { amountRupees: '', memo: '' },
  });

  const watchedAmount = watch('amountRupees');
  const watchedMemo = watch('memo') ?? '';
  const parsedPreview = parseRupeesToPaise(watchedAmount || '');

  const loadBalance = useCallback(async () => {
    try {
      const res = await fetchWallet();
      setBalance(res.balance);
    } catch {
      // Wallet error surfaced on action if session expired
    }
  }, []);

  useEffect(() => {
    void loadBalance();
  }, [loadBalance]);

  const onFormValid = (values: SpendFormValues) => {
    const amountPaise = parseRupeesToPaise(values.amountRupees);
    if (amountPaise === null) {
      return;
    }
    const memo = values.memo.length > 0 ? values.memo : null;
    const signature = `SPEND:${amountPaise}:${memo === null ? 'null' : JSON.stringify(memo)}`;
    const idempotencyKey = idempotency.ensureKeyFor(signature);
    setApiError(null);
    setCreatedEntry(null);
    setPendingConfirm({ amountPaise, memo, signature, idempotencyKey });
  };

  const handleConfirmSpend = async () => {
    if (!pendingConfirm) {
      return;
    }
    const { amountPaise, memo, signature } = pendingConfirm;
    try {
      const result = await idempotency.run(signature, (key) =>
        createSpend({ amount: amountPaise, memo }, key),
      );
      if (result.skipped) {
        return;
      }
      setCreatedEntry(result.value);
      setPendingConfirm(null);
      idempotency.resetKey();
      reset({ amountRupees: '', memo: '' });
      await loadBalance();
    } catch (err) {
      const parsed = parseApiError(err);
      setApiError(parsed);
      setPendingConfirm(null);
      if (!parsed.isNetworkOrServerFailure) {
        idempotency.resetKey();
      }
    }
  };

  return (
    <div className="mx-auto max-w-xl space-y-6">
      <div>
        <h1 className="text-2xl font-semibold tracking-tight text-slate-900">Spend Funds</h1>
        <p className="mt-1 text-sm text-slate-600">
          Record a debit from your business wallet. You will confirm before funds are deducted.
        </p>
      </div>

      <div className="rounded-xl border border-slate-200 bg-white px-5 py-4 shadow-sm">
        <p className="text-xs font-medium uppercase tracking-wide text-slate-500">
          Available Balance
        </p>
        <p className="mt-1 tabular-nums text-2xl font-semibold text-slate-900">
          {balance !== null ? formatInrFromPaise(balance) : '—'}
        </p>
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
                  Recorded spend of {formatInrFromPaise(createdEntry.amount)}
                </p>
                <p className="mt-1 font-mono text-xs text-emerald-700">
                  Entry {createdEntry.id} · seq #{createdEntry.seq} ·{' '}
                  {formatIstDateTime(createdEntry.createdAt)}
                </p>
                <Link
                  to={`/entries/${encodeURIComponent(createdEntry.id)}`}
                  className="mt-2 inline-block text-xs font-medium underline"
                >
                  View entry or issue refund
                </Link>
              </div>
            </div>
          </div>
        )}

        <form onSubmit={handleSubmit(onFormValid)} noValidate className="space-y-4">
          <div>
            <label htmlFor="spend-amount" className="block text-sm font-medium text-slate-700">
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
                id="spend-amount"
                type="text"
                inputMode="decimal"
                placeholder="250.00"
                {...register('amountRupees')}
                className="block w-full rounded-lg border border-slate-300 bg-white py-2.5 pl-8 pr-3.5 tabular-nums text-sm text-slate-900 placeholder:text-slate-400"
                aria-invalid={errors.amountRupees ? 'true' : 'false'}
                aria-describedby={errors.amountRupees ? 'spend-amount-error' : 'spend-amount-help'}
              />
            </div>
            {errors.amountRupees ? (
              <p id="spend-amount-error" className="mt-1.5 text-xs text-rose-600">
                {errors.amountRupees.message}
              </p>
            ) : (
              <p id="spend-amount-help" className="mt-1.5 text-xs text-slate-500">
                Range: ₹0.01 to ₹1,00,000.00
                {parsedPreview !== null && (
                  <span className="ml-2 font-mono text-slate-600">
                    = {parsedPreview.toLocaleString('en-IN')} paise
                  </span>
                )}
              </p>
            )}
          </div>

          <div>
            <div className="flex items-center justify-between">
              <label htmlFor="spend-memo" className="block text-sm font-medium text-slate-700">
                Memo <span className="font-normal text-slate-500">(optional)</span>
              </label>
              <span className="text-xs text-slate-500">
                {watchedMemo.length}/{MAX_MEMO_LENGTH}
              </span>
            </div>
            <input
              id="spend-memo"
              type="text"
              placeholder="Cloud hosting invoice, team lunch, etc."
              {...register('memo')}
              className="mt-1.5 block w-full rounded-lg border border-slate-300 bg-white px-3.5 py-2.5 text-sm text-slate-900 placeholder:text-slate-400"
              aria-invalid={errors.memo ? 'true' : 'false'}
              aria-describedby={errors.memo ? 'spend-memo-error' : undefined}
            />
            {errors.memo && (
              <p id="spend-memo-error" className="mt-1.5 text-xs text-rose-600">
                {errors.memo.message}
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
              <ArrowUpRight className="h-4 w-4" aria-hidden="true" />
            )}
            {apiError?.isNetworkOrServerFailure ? 'Retry spend' : 'Review spend'}
          </button>
        </form>
      </div>

      <ConfirmModal
        open={pendingConfirm !== null}
        title="Confirm spend"
        description="Please review the debit details before submitting."
        confirmLabel="Confirm & spend"
        confirmTone="danger"
        isBusy={idempotency.isSubmitting}
        details={
          pendingConfirm
            ? [
                { label: 'Amount', value: formatInrFromPaise(pendingConfirm.amountPaise) },
                { label: 'Paise', value: pendingConfirm.amountPaise.toLocaleString('en-IN') },
                { label: 'Memo', value: pendingConfirm.memo ?? '—' },
                { label: 'Idempotency-Key', value: pendingConfirm.idempotencyKey, mono: true },
              ]
            : []
        }
        onConfirm={() => void handleConfirmSpend()}
        onCancel={() => setPendingConfirm(null)}
      />
    </div>
  );
}
