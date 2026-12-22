export const MIN_AMOUNT_PAISE = 1;
export const MAX_AMOUNT_PAISE = 10_000_000;
export const MAX_MEMO_LENGTH = 140;

const RUPEE_INPUT_PATTERN = /^\d+(\.\d{1,2})?$/;
const IN_INTEGER_FORMATTER = new Intl.NumberFormat('en-IN');

/**
 * Parses a decimal rupee string (e.g. "1000", "250.5", "99.99") into exact integer paise
 * using string/BigInt arithmetic so floating-point rounding never occurs.
 */
export function parseRupeesToPaise(raw: string): number | null {
  const trimmed = raw.trim();
  if (!RUPEE_INPUT_PATTERN.test(trimmed)) {
    return null;
  }
  const [wholePart, fracPart = ''] = trimmed.split('.');
  const fracPadded = fracPart.padEnd(2, '0');
  const total = BigInt(wholePart) * 100n + BigInt(fracPadded);
  if (total < BigInt(MIN_AMOUNT_PAISE) || total > BigInt(MAX_AMOUNT_PAISE)) {
    return null;
  }
  return Number(total);
}

/**
 * Formats whole integer paise in Indian currency style (e.g. 10000000 -> "₹1,00,000.00").
 */
export function formatInrFromPaise(paise: number): string {
  const value = BigInt(Math.trunc(paise));
  const negative = value < 0n;
  const abs = negative ? -value : value;
  const whole = abs / 100n;
  const frac = (abs % 100n).toString().padStart(2, '0');
  return `${negative ? '-' : ''}₹${IN_INTEGER_FORMATTER.format(whole)}.${frac}`;
}
