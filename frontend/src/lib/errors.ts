import axios from 'axios';
import type { ErrorResponse } from '../types/api';

export interface ParsedApiError {
  status: number | null;
  code: string;
  message: string;
  detail: string;
  isNetworkOrServerFailure: boolean;
}

const FRIENDLY_MESSAGES: Record<string, string> = {
  VALIDATION: 'Please check your input and try again.',
  INVALID_CREDENTIALS: 'Invalid email or password. Please check your credentials and try again.',
  EMAIL_TAKEN: 'An account with this email already exists. Try signing in instead.',
  UNAUTHENTICATED: 'Your session expired or is invalid. Please sign in again.',
  INSUFFICIENT_FUNDS: 'Not enough balance for this payment.',
  REFUND_EXCEEDS_SPEND: 'Refund amount exceeds the remaining refundable amount for this spend.',
  IDEMPOTENCY_MISMATCH:
    'This idempotency key was already used for a different request. Start a new action to try again.',
  NOT_FOUND: 'The requested transaction was not found for your business.',
  INTERNAL_ERROR:
    'Something went wrong on the server. You can safely retry — your idempotency key prevents duplicate charges.',
};

export function parseApiError(error: unknown): ParsedApiError {
  if (axios.isAxiosError<ErrorResponse>(error)) {
    const status = error.response?.status ?? null;
    const data = error.response?.data;

    if (!error.response) {
      return {
        status: null,
        code: 'NETWORK_ERROR',
        message:
          'Unable to reach the server. Check your connection and retry — your idempotency key prevents duplicate charges.',
        detail: 'Network error',
        isNetworkOrServerFailure: true,
      };
    }

    if (data && typeof data === 'object' && typeof data.code === 'string') {
      const detail = typeof data.detail === 'string' ? data.detail : '';
      const message =
        data.code === 'VALIDATION' && detail
          ? detail
          : (FRIENDLY_MESSAGES[data.code] ?? detail) || 'Request failed. Please try again.';
      return {
        status,
        code: data.code,
        message,
        detail,
        isNetworkOrServerFailure: status !== null && status >= 500,
      };
    }

    return {
      status,
      code: `HTTP_${status}`,
      message:
        status !== null && status >= 500
          ? FRIENDLY_MESSAGES.INTERNAL_ERROR
          : 'Request could not be completed. Please try again.',
      detail: error.message,
      isNetworkOrServerFailure: status !== null && status >= 500,
    };
  }

  return {
    status: null,
    code: 'UNKNOWN_ERROR',
    message: 'An unexpected error occurred. Please try again.',
    detail: error instanceof Error ? error.message : 'Unknown error',
    isNetworkOrServerFailure: false,
  };
}
