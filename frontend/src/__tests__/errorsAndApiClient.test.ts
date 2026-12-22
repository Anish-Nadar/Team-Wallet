import { afterEach, describe, expect, it, vi } from 'vitest';
import axios, { AxiosError, type InternalAxiosRequestConfig } from 'axios';
import { parseApiError } from '../lib/errors';
import {
  apiClient,
  getStoredToken,
  registerUnauthorizedHandler,
  setStoredToken,
} from '../lib/apiClient';

function createAxiosHttpError(
  status: number,
  data: unknown,
  url: string = '/api/wallet',
): AxiosError {
  const config = { url, headers: new axios.AxiosHeaders() } as InternalAxiosRequestConfig;
  return new AxiosError(
    `Request failed with status code ${status}`,
    'ERR_BAD_REQUEST',
    config,
    {},
    {
      status,
      statusText: 'Error',
      headers: {},
      config,
      data,
    },
  );
}

describe('parseApiError', () => {
  it('classifies network errors (no response) as retryable server/network failures', () => {
    const config = { url: '/api/topups', headers: new axios.AxiosHeaders() } as InternalAxiosRequestConfig;
    const err = new AxiosError('Network Error', 'ERR_NETWORK', config);
    const parsed = parseApiError(err);
    expect(parsed.code).toBe('NETWORK_ERROR');
    expect(parsed.status).toBeNull();
    expect(parsed.isNetworkOrServerFailure).toBe(true);
  });

  it('maps deterministic 4xx backend error codes cleanly and marks non-retryable', () => {
    const insufficient = parseApiError(
      createAxiosHttpError(409, { code: 'INSUFFICIENT_FUNDS', detail: 'Balance too low' }),
    );
    expect(insufficient.message).toBe('Not enough balance for this payment.');
    expect(insufficient.isNetworkOrServerFailure).toBe(false);

    const validation = parseApiError(
      createAxiosHttpError(400, { code: 'VALIDATION', detail: 'Amount must be >= 1' }),
    );
    expect(validation.message).toBe('Amount must be >= 1');
    expect(validation.isNetworkOrServerFailure).toBe(false);

    const mismatch = parseApiError(
      createAxiosHttpError(422, { code: 'IDEMPOTENCY_MISMATCH', detail: 'Hash mismatch' }),
    );
    expect(mismatch.code).toBe('IDEMPOTENCY_MISMATCH');
    expect(mismatch.isNetworkOrServerFailure).toBe(false);

    const refundExcess = parseApiError(
      createAxiosHttpError(409, { code: 'REFUND_EXCEEDS_SPEND', detail: 'Too high' }),
    );
    expect(refundExcess.code).toBe('REFUND_EXCEEDS_SPEND');
    expect(refundExcess.isNetworkOrServerFailure).toBe(false);
  });

  it('marks 5xx errors as retryable network/server failures', () => {
    const serverErr = parseApiError(
      createAxiosHttpError(500, { code: 'INTERNAL_ERROR', detail: 'boom' }),
    );
    expect(serverErr.code).toBe('INTERNAL_ERROR');
    expect(serverErr.isNetworkOrServerFailure).toBe(true);
  });

  it('handles non-Axios errors', () => {
    const parsed = parseApiError(new Error('unexpected failure'));
    expect(parsed.code).toBe('UNKNOWN_ERROR');
    expect(parsed.isNetworkOrServerFailure).toBe(false);
  });
});

describe('apiClient interceptors', () => {
  const originalAdapter = apiClient.defaults.adapter;
  afterEach(() => {
    apiClient.defaults.adapter = originalAdapter;
    registerUnauthorizedHandler(null);
  });

  it('clears token and triggers unauthorized handler on 401 for protected routes', async () => {
    const onUnauthorized = vi.fn();
    registerUnauthorizedHandler(onUnauthorized);
    setStoredToken('sample-token');

    apiClient.defaults.adapter = async (config) => {
      throw createAxiosHttpError(401, { code: 'UNAUTHENTICATED', detail: 'Expired' }, config.url);
    };

    await expect(apiClient.get('/api/wallet')).rejects.toThrow();
    expect(getStoredToken()).toBeNull();
    expect(onUnauthorized).toHaveBeenCalledTimes(1);
    registerUnauthorizedHandler(null);
  });

  it('does not trigger unauthorized handler on 401 from /api/login', async () => {
    const onUnauthorized = vi.fn();
    registerUnauthorizedHandler(onUnauthorized);
    setStoredToken('existing-token');

    apiClient.defaults.adapter = async (config) => {
      throw createAxiosHttpError(401, { code: 'INVALID_CREDENTIALS', detail: 'Bad' }, config.url);
    };

    await expect(apiClient.post('/api/login', { email: 'a@b.com', password: 'x' })).rejects.toThrow();
    expect(getStoredToken()).toBe('existing-token');
    expect(onUnauthorized).not.toHaveBeenCalled();
    registerUnauthorizedHandler(null);
  });
});
