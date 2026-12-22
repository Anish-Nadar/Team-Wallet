import { useCallback, useEffect, useState } from 'react';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { z } from 'zod';
import { Link, useParams } from 'react-router-dom';
import { ArrowLeft, CheckCircle2, RotateCcw } from 'lucide-react';
import { fetchEntry } from '../api/ledger';
import { createRefund } from '../api/wallet';
import { useIdempotentAction } from '../hooks/useIdempotentAction';
import { parseApiError, type ParsedApiError } from '../lib/errors';
import { formatInrFromPaise, parseRupeesToPaise } from '../lib/money';
import { formatIstDateTime } from '../lib/time';
import type { EntryResponse } from '../types/api';
import { ConfirmModal } from '../components/ConfirmModal';
import { ErrorAlert } from '../components/ErrorAlert';
import { Spinner } from '../components/Spinner';

const refundSchema = z.object({
  amountRupees: z
    .string()
    .trim()
    .min(1, 'Enter a refund amount in rupees')
    .refine(
      (val) => parseRupeesToPaise(val) !== null,
      'Enter an amount between ₹0.01 and ₹1,00,000.00 (up to 2 decimal places)',
    ),
});

type RefundFormValues = z.infer<typeof refundSchema>;

interface PendingRefund {
  amountPaise: number;
  signature: string;
  idempotencyKey: string;
}

export function RefundPage() {
  const { spendId } = useParams<{ spendId: string }>();
  const [spend, setSpend] = useState<EntryResponse | null>(null);
  const [loadingSpend, setLoadingSpend] = useState(true);
  const [loadError, setLoadError] = useState<ParsedApiError | null>(null);
  const [apiError, setApiError] = useState<ParsedApiError | null>(null);
  const [refundEntry, setRefundEntry] = useState<EntryResponse | null>(null);
  const [pendingConfirm, setPendingConfirm] = useState<PendingRefund | null>(null);
  const idempotency = useIdempotentAction();

  const {
    register,
    handleSubmit,
    reset,
    watch,
    formState: { errors },
  } = useForm<RefundFormValues>({
    resolver: zodResolver(refundSchema),
    defaultValues: { amountRupees: '' },
  });

  const watchedAmount = watch('amountRupees');
  const parsedPreview = parseRupeesToPaise(watchedAmount || '');

  const { resetKey } = idempotency;

  const loadSpend = useCallback(
    async (id: string) => {
      setLoadingSpend(true);
      setLoadError(null);
      setApiError(null);
      setRefundEntry(null);
      setPendingConfirm(null);
      resetKey();
      try {
        const entry = await fetchEntry(id);
        setSpend(entry);
      } catch (err) {
        setSpend(null);
        setLoadError(parseApiError(err));
      } finally {
        setLoadingSpend(false);
      }
    },
    [resetKey],
  );

  useEffect(() => {
    if (spendId) {
      void loadSpend(spendId);
    }
  }, [spendId, loadSpend]);

  const onFormValid = (values: RefundFormValues) => {
    if (!spendId) {
      return;
    }
    const amountPaise = parseRupeesToPaise(values.amountRupees);
    if (amountPaise === null) {
      return;
    }
    const signature = `REFUND:${spendId}:${amountPaise}`;
    const idempotencyKey = idempotency.ensureKeyFor(signature);
    setApiError(null);
    setRefundEntry(null);
    setPendingConfirm({ amountPaise, signature, idempotencyKey });
  };

  const handleConfirmRefund = async () => {
    if (!spendId || !pendingConfirm) {
      return;
    }
    const { amountPaise, signature } = pendingConfirm;
    try {
      const result = await idempotency.run(signature, (key) =>
        createRefund(spendId, { amount: amountPaise }, key),
      );
      if (result.skipped) {
        return;
      }
      setRefundEntry(result.value);
      setPendingConfirm(null);
      idempotency.resetKey();
      reset({ amountRupees: '' });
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
      <Link
        to="/ledger"
        className="inline-flex items-center gap-1.5 text-sm font-medium text-slate-600 hover:text-slate-900"
      >
        <ArrowLeft className="h-4 w-4" aria-hidden="true" />
        Back to transactions
      </Link>

      <div>
        <h1 className="text-2xl font-semibold tracking-tight text-slate-900">Issue Refund</h1>
        <p className="mt-1 text-sm text-slate-600">
          Refund a spend in part or in full. The original spend entry remains immutable.
        </p>
      </div>

      {loadingSpend ? (
        <div className="flex items-center justify-center gap-2 rounded-2xl border border-slate-200 bg-white px-6 py-10 text-sm text-slate-500">
          <Spinner /> Loading original spend…
        </div>
      ) : loadError ? (
        <ErrorAlert message={loadError.message} code={loadError.code} />
      ) : spend && spend.type !== 'SPEND' ? (
        <ErrorAlert
          message="Only SPEND transactions can be refunded."
          code="VALIDATION"
        />
      ) : spend ? (
        <>
          <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
            <p className="text-xs font-medium uppercase tracking-wide text-slate-500">
              Original Spend
            </p>
            <div className="mt-2 flex flex-wrap items-baseline justify-between gap-2">
              <p className="tabular-nums text-2xl font-semibold text-slate-900">
                {formatInrFromPaise(spend.amount)}
              </p>
              <span className="font-mono text-xs text-slate-500">
                {spend.day} · seq #{spend.seq}
              </span>
            </div>
            <p className="mt-1 break-all font-mono text-xs text-slate-500">{spend.id}</p>
            {spend.memo && <p className="mt-1.5 text-sm text-slate-700">{spend.memo}</p>}
            <p className="mt-1 text-xs text-slate-500">{formatIstDateTime(spend.createdAt)}</p>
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

            {refundEntry && (
              <div
                role="status"
                className="mb-5 rounded-xl border border-emerald-200 bg-emerald-50 p-4 text-sm text-emerald-900"
              >
                <div className="flex items-start gap-2.5">
                  <CheckCircle2 className="mt-0.5 h-4 w-4 shrink-0 text-emerald-600" />
                  <div className="min-w-0 flex-1">
                    <p className="font-medium">
                      Refunded {formatInrFromPaise(refundEntry.amount)}
                    </p>
                    <p className="mt-1 font-mono text-xs text-emerald-700">
                      Refund entry {refundEntry.id} · seq #{refundEntry.seq}
                    </p>
                    <Link
                      to={`/entries/${encodeURIComponent(refundEntry.id)}`}
                      className="mt-2 inline-block text-xs font-medium underline"
                    >
                      View refund entry details
                    </Link>
                  </div>
                </div>
              </div>
            )}

            <form onSubmit={handleSubmit(onFormValid)} noValidate className="space-y-4">
              <div>
                <label htmlFor="refund-amount" className="block text-sm font-medium text-slate-700">
                  Refund amount (INR)
                </label>
                <div className="relative mt-1.5">
                  <span
                    className="pointer-events-none absolute inset-y-0 left-0 flex items-center pl-3.5 text-sm text-slate-500"
                    aria-hidden="true"
                  >
                    ₹
                  </span>
                  <input
                    id="refund-amount"
                    type="text"
                    inputMode="decimal"
                    placeholder={(spend.amount / 100).toFixed(2)}
                    {...register('amountRupees')}
                    className="block w-full rounded-lg border border-slate-300 bg-white py-2.5 pl-8 pr-3.5 tabular-nums text-sm text-slate-900 placeholder:text-slate-400"
                    aria-invalid={errors.amountRupees ? 'true' : 'false'}
                    aria-describedby={
                      errors.amountRupees ? 'refund-amount-error' : 'refund-amount-help'
                    }
                  />
                </div>
                {errors.amountRupees ? (
                  <p id="refund-amount-error" className="mt-1.5 text-xs text-rose-600">
                    {errors.amountRupees.message}
                  </p>
                ) : (
                  <p id="refund-amount-help" className="mt-1.5 text-xs text-slate-500">
                    The backend enforces that total refunds never exceed{' '}
                    {formatInrFromPaise(spend.amount)}.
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
                className="flex w-full items-center justify-center gap-2 rounded-lg bg-amber-700 px-4 py-2.5 text-sm font-medium text-white hover:bg-amber-800 disabled:opacity-60"
              >
                {idempotency.isSubmitting ? (
                  <Spinner />
                ) : (
                  <RotateCcw className="h-4 w-4" aria-hidden="true" />
                )}
                {apiError?.isNetworkOrServerFailure ? 'Retry refund' : 'Review refund'}
              </button>
            </form>
          </div>

          <ConfirmModal
            open={pendingConfirm !== null}
            title="Confirm refund"
            description="A new immutable REFUND entry will be appended to the ledger."
            confirmLabel="Confirm & refund"
            isBusy={idempotency.isSubmitting}
            details={
              pendingConfirm
                ? [
                    { label: 'Refund Amount', value: formatInrFromPaise(pendingConfirm.amountPaise) },
                    { label: 'Original Spend', value: spend.id, mono: true },
                    { label: 'Idempotency-Key', value: pendingConfirm.idempotencyKey, mono: true },
                  ]
                : []
            }
            onConfirm={() => void handleConfirmRefund()}
            onCancel={() => setPendingConfirm(null)}
          />
        </>
      ) : null}
    </div>
  );
}
