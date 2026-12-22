import { describe, expect, it } from 'vitest';
import { formatInrFromPaise, parseRupeesToPaise } from '../lib/money';
import { formatIstDateTime, todayInIst } from '../lib/time';
import { decodeJwtClaims, isTokenExpired } from '../lib/jwt';

function makeFakeJwt(payload: Record<string, unknown>): string {
  const encode = (obj: Record<string, unknown>) =>
    btoa(JSON.stringify(obj)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
  return `${encode({ alg: 'HS256', typ: 'JWT' })}.${encode(payload)}.sig`;
}

describe('money formatting and parsing', () => {
  it('parses valid rupee strings into exact integer paise without float rounding', () => {
    expect(parseRupeesToPaise('0.01')).toBe(1);
    expect(parseRupeesToPaise('250.5')).toBe(25050);
    expect(parseRupeesToPaise('19.99')).toBe(1999);
    expect(parseRupeesToPaise('100000.00')).toBe(10_000_000);
    expect(parseRupeesToPaise('  42.05  ')).toBe(4205);
  });

  it('rejects out-of-range, negative, zero, non-numeric, or >2 decimal inputs', () => {
    expect(parseRupeesToPaise('')).toBeNull();
    expect(parseRupeesToPaise('0')).toBeNull();
    expect(parseRupeesToPaise('0.00')).toBeNull();
    expect(parseRupeesToPaise('-10')).toBeNull();
    expect(parseRupeesToPaise('100000.01')).toBeNull();
    expect(parseRupeesToPaise('10.123')).toBeNull();
    expect(parseRupeesToPaise('1e3')).toBeNull();
    expect(parseRupeesToPaise('abc')).toBeNull();
  });

  it('formats paise in Indian currency grouping', () => {
    expect(formatInrFromPaise(0)).toBe('₹0.00');
    expect(formatInrFromPaise(1)).toBe('₹0.01');
    expect(formatInrFromPaise(25050)).toBe('₹250.50');
    expect(formatInrFromPaise(10_000_000)).toBe('₹1,00,000.00');
    expect(formatInrFromPaise(-123456)).toBe('-₹1,234.56');
  });
});

describe('IST time formatting', () => {
  it('returns todayInIst as YYYY-MM-DD', () => {
    expect(todayInIst()).toMatch(/^\d{4}-\d{2}-\d{2}$/);
  });

  it('converts UTC timestamps across the IST midnight boundary', () => {
    // 2026-12-20 19:00:00 UTC === 2026-12-21 00:30:00 IST
    const formatted = formatIstDateTime('2026-12-20T19:00:00Z');
    expect(formatted).toContain('21 Dec 2026');
    expect(formatted).toMatch(/12:30:00\s*am/i);
    expect(formatted.endsWith('IST')).toBe(true);
  });

  it('returns the original string for invalid timestamps', () => {
    expect(formatIstDateTime('not-a-timestamp')).toBe('not-a-timestamp');
  });
});

describe('JWT payload helpers', () => {
  it('decodes valid claims and checks expiration', () => {
    const token = makeFakeJwt({
      userId: 'usr_1',
      businessId: 'biz_1',
      email: 'owner@acme.test',
      exp: 2_000_000_000,
    });
    const claims = decodeJwtClaims(token);
    expect(claims).toEqual({
      userId: 'usr_1',
      businessId: 'biz_1',
      email: 'owner@acme.test',
      exp: 2_000_000_000,
    });
    expect(isTokenExpired(claims!, 1_999_999_999_000)).toBe(false);
    expect(isTokenExpired(claims!, 2_000_000_000_000)).toBe(true);
  });

  it('returns null for malformed JWTs or missing required claims', () => {
    expect(decodeJwtClaims('bad')).toBeNull();
    expect(decodeJwtClaims(makeFakeJwt({ userId: 'usr_1' }))).toBeNull();
  });
});
