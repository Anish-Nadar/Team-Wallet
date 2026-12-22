import { useCallback, useRef, useState } from 'react';
import { generateIdempotencyKey } from '../lib/idempotency';

/**
 * Manages a single Idempotency-Key per logical user action.
 * - Reuses the same key if the user retries the exact same payload after a failure.
 * - Rotates the key only when the action signature changes or after explicit reset.
 * - Uses a synchronous ref guard so rapid double-clicks cannot fire two requests.
 */
export function useIdempotentAction() {
  const pendingRef = useRef<{ signature: string; key: string } | null>(null);
  const inFlightRef = useRef(false);
  const [currentKey, setCurrentKey] = useState<string | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);

  const ensureKeyFor = useCallback((signature: string): string => {
    if (pendingRef.current && pendingRef.current.signature === signature) {
      return pendingRef.current.key;
    }
    const nextKey = generateIdempotencyKey();
    pendingRef.current = { signature, key: nextKey };
    setCurrentKey(nextKey);
    return nextKey;
  }, []);

  const resetKey = useCallback(() => {
    pendingRef.current = null;
    setCurrentKey(null);
  }, []);

  const run = useCallback(
    async <T,>(
      signature: string,
      action: (idempotencyKey: string) => Promise<T>,
    ): Promise<{ skipped: true } | { skipped: false; key: string; value: T }> => {
      if (inFlightRef.current) {
        return { skipped: true };
      }
      inFlightRef.current = true;
      setIsSubmitting(true);
      const key = ensureKeyFor(signature);
      try {
        const value = await action(key);
        return { skipped: false, key, value };
      } finally {
        inFlightRef.current = false;
        setIsSubmitting(false);
      }
    },
    [ensureKeyFor],
  );

  return { currentKey, isSubmitting, ensureKeyFor, resetKey, run };
}
