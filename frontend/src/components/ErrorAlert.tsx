import { AlertCircle } from 'lucide-react';

interface ErrorAlertProps {
  message: string;
  code?: string;
}

export function ErrorAlert({ message, code }: ErrorAlertProps) {
  return (
    <div
      role="alert"
      className="flex items-start gap-2.5 rounded-lg border border-rose-200 bg-rose-50 px-3.5 py-3 text-sm text-rose-800"
    >
      <AlertCircle className="mt-0.5 h-4 w-4 shrink-0 text-rose-600" aria-hidden="true" />
      <div className="min-w-0 flex-1">
        <p className="font-medium leading-5">{message}</p>
        {code && (
          <p className="mt-0.5 font-mono text-[11px] uppercase tracking-wide text-rose-700">
            Code: {code}
          </p>
        )}
      </div>
    </div>
  );
}
