import { ArrowDownLeft, ArrowUpRight, RotateCcw } from 'lucide-react';
import type { LedgerEntryType } from '../types/api';

const STYLES: Record<
  LedgerEntryType,
  { label: string; badge: string; sign: string; amount: string }
> = {
  TOPUP: {
    label: 'Top-up',
    badge: 'bg-emerald-50 text-emerald-700 ring-emerald-200',
    sign: '+',
    amount: 'text-emerald-700',
  },
  SPEND: {
    label: 'Spend',
    badge: 'bg-rose-50 text-rose-700 ring-rose-200',
    sign: '−',
    amount: 'text-slate-900',
  },
  REFUND: {
    label: 'Refund',
    badge: 'bg-amber-50 text-amber-800 ring-amber-200',
    sign: '+',
    amount: 'text-emerald-700',
  },
};

export function EntryTypeBadge({ type }: { type: LedgerEntryType }) {
  const style = STYLES[type];
  const Icon =
    type === 'TOPUP' ? ArrowDownLeft : type === 'SPEND' ? ArrowUpRight : RotateCcw;
  return (
    <span
      className={`inline-flex items-center gap-1 rounded-full px-2.5 py-0.5 text-xs font-medium ring-1 ring-inset ${style.badge}`}
    >
      <Icon className="h-3 w-3" aria-hidden="true" />
      {style.label}
    </span>
  );
}

export function getEntryAmountStyle(type: LedgerEntryType) {
  return STYLES[type];
}
