export type LedgerEntryType = 'TOPUP' | 'SPEND' | 'REFUND';

export type ErrorCode =
  | 'VALIDATION'
  | 'UNAUTHENTICATED'
  | 'INVALID_CREDENTIALS'
  | 'NOT_FOUND'
  | 'EMAIL_TAKEN'
  | 'INSUFFICIENT_FUNDS'
  | 'REFUND_EXCEEDS_SPEND'
  | 'IDEMPOTENCY_MISMATCH'
  | 'INTERNAL_ERROR';

export interface ErrorResponse {
  code: ErrorCode | string;
  detail: string;
}

export interface HealthResponse {
  ok: boolean;
}

export interface SignupRequest {
  businessName: string;
  email: string;
  password: string;
}

export interface SignupResponse {
  token: string;
  businessId: string;
  userId: string;
}

export interface LoginRequest {
  email: string;
  password: string;
}

export interface LoginResponse {
  token: string;
}

export interface WalletResponse {
  balance: number;
}

export interface TopupRequest {
  amount: number;
}

export interface SpendRequest {
  amount: number;
  memo?: string | null;
}

export interface RefundRequest {
  amount: number;
}

export interface EntryResponse {
  id: string;
  type: LedgerEntryType;
  amount: number;
  memo: string | null;
  refundOf: string | null;
  createdAt: string;
  day: string;
  seq: number;
  previousDigest: string;
  digest: string;
}

export interface LedgerResponse {
  day: string;
  entries: EntryResponse[];
}

export interface LedgerVerifyResponse {
  day: string;
  ok: boolean;
  count: number;
  lastDigest: string;
  firstBadEntryId: string | null;
}
