import { describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import axios, { AxiosError, type InternalAxiosRequestConfig } from 'axios';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { TopupPage } from '../pages/TopupPage';
import { SpendPage } from '../pages/SpendPage';
import { RefundPage } from '../pages/RefundPage';
import type { EntryResponse } from '../types/api';
import * as walletApi from '../api/wallet';
import * as ledgerApi from '../api/ledger';

vi.mock('../api/wallet', () => ({
  fetchWallet: vi.fn(),
  createTopup: vi.fn(),
  createSpend: vi.fn(),
  createRefund: vi.fn(),
}));

vi.mock('../api/ledger', () => ({
  fetchEntry: vi.fn(),
}));

function makeHttpError(status: number, code: string, detail: string): AxiosError {
  const config = { url: '/api/test', headers: new axios.AxiosHeaders() } as InternalAxiosRequestConfig;
  return new AxiosError(detail, 'ERR_BAD_REQUEST', config, {}, {
    status,
    statusText: 'Error',
    headers: {},
    config,
    data: { code, detail },
  });
}

function makeNetworkError(): AxiosError {
  const config = { url: '/api/test', headers: new axios.AxiosHeaders() } as InternalAxiosRequestConfig;
  return new AxiosError('Network Error', 'ERR_NETWORK', config);
}

const sampleSpend = {
  id: 'ent_spend_1',
  type: 'SPEND' as const,
  amount: 25000,
  memo: 'Coffee',
  refundOf: null,
  createdAt: '2026-12-21T06:00:00Z',
  day: '2026-12-21',
  seq: 2,
  previousDigest: 'a'.repeat(64),
  digest: 'b'.repeat(64),
};

describe('idempotency key lifecycle', () => {
  it('reuses the exact same Idempotency-Key when retrying TopupPage after a network error', async () => {
    const user = userEvent.setup();
    vi.mocked(walletApi.fetchWallet).mockResolvedValue({ balance: 0 });
    const capturedKeys: string[] = [];
    vi.mocked(walletApi.createTopup)
      .mockImplementationOnce(async (_payload, key) => {
        capturedKeys.push(key);
        throw makeNetworkError();
      })
      .mockImplementationOnce(async (_payload, key) => {
        capturedKeys.push(key);
        return { ...sampleSpend, id: 'ent_top_1', type: 'TOPUP', amount: 10000, memo: null, seq: 1 };
      });

    render(
      <MemoryRouter>
        <TopupPage />
      </MemoryRouter>,
    );

    await user.type(screen.getByLabelText(/amount \(inr\)/i), '100');
    await user.click(screen.getByRole('button', { name: /add funds/i }));

    await waitFor(() =>
      expect(screen.getByRole('alert')).toHaveTextContent(/unable to reach the server/i),
    );
    expect(screen.getByText(new RegExp(capturedKeys[0]))).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /retry top-up/i }));
    await waitFor(() =>
      expect(screen.getByRole('status')).toHaveTextContent(/added ₹100\.00/i),
    );

    expect(capturedKeys).toHaveLength(2);
    expect(capturedKeys[1]).toBe(capturedKeys[0]);
  });

  it('resets the Idempotency-Key on SpendPage after a deterministic 409 INSUFFICIENT_FUNDS', async () => {
    const user = userEvent.setup();
    vi.mocked(walletApi.fetchWallet).mockResolvedValue({ balance: 5000 });
    const capturedKeys: string[] = [];
    vi.mocked(walletApi.createSpend)
      .mockImplementationOnce(async (_payload, key) => {
        capturedKeys.push(key);
        throw makeHttpError(409, 'INSUFFICIENT_FUNDS', 'Low balance');
      })
      .mockImplementationOnce(async (_payload, key) => {
        capturedKeys.push(key);
        return { ...sampleSpend, id: 'ent_spend_2', amount: 10000, memo: null };
      });

    render(
      <MemoryRouter>
        <SpendPage />
      </MemoryRouter>,
    );

    await user.type(screen.getByLabelText(/amount \(inr\)/i), '100');
    await user.click(screen.getByRole('button', { name: /review spend/i }));
    await user.click(screen.getByRole('button', { name: /confirm & spend/i }));

    await waitFor(() =>
      expect(screen.getByRole('alert')).toHaveTextContent(/not enough balance for this payment/i),
    );

    // Retry same payload after deterministic 409 -> must generate a fresh key
    await user.click(screen.getByRole('button', { name: /review spend/i }));
    await user.click(screen.getByRole('button', { name: /confirm & spend/i }));

    await waitFor(() =>
      expect(screen.getByRole('status')).toHaveTextContent(/recorded spend of ₹100\.00/i),
    );

    expect(capturedKeys).toHaveLength(2);
    expect(capturedKeys[1]).not.toBe(capturedKeys[0]);
  });

  it('resets the Idempotency-Key on RefundPage after 409 REFUND_EXCEEDS_SPEND and reuses after 500', async () => {
    const user = userEvent.setup();
    vi.mocked(ledgerApi.fetchEntry).mockResolvedValue(sampleSpend);
    const capturedKeys: string[] = [];
    vi.mocked(walletApi.createRefund)
      .mockImplementationOnce(async (_id, _payload, key) => {
        capturedKeys.push(key);
        throw makeHttpError(409, 'REFUND_EXCEEDS_SPEND', 'Exceeds spend');
      })
      .mockImplementationOnce(async (_id, _payload, key) => {
        capturedKeys.push(key);
        throw makeHttpError(500, 'INTERNAL_ERROR', 'Temporary error');
      })
      .mockImplementationOnce(async (_id, _payload, key) => {
        capturedKeys.push(key);
        return {
          ...sampleSpend,
          id: 'ent_ref_1',
          type: 'REFUND',
          amount: 10000,
          memo: null,
          refundOf: sampleSpend.id,
          seq: 3,
        };
      });

    render(
      <MemoryRouter initialEntries={[`/refunds/${sampleSpend.id}`]}>
        <Routes>
          <Route path="/refunds/:spendId" element={<RefundPage />} />
        </Routes>
      </MemoryRouter>,
    );

    await waitFor(() =>
      expect(screen.getByLabelText(/refund amount/i)).toBeInTheDocument(),
    );

    await user.type(screen.getByLabelText(/refund amount/i), '100');
    await user.click(screen.getByRole('button', { name: /review refund/i }));
    await user.click(screen.getByRole('button', { name: /confirm & refund/i }));
    await waitFor(() =>
      expect(screen.getByRole('alert')).toHaveTextContent(/exceeds the remaining refundable/i),
    );

    // Deterministic 409 reset key -> next call has a new key (key[1] !== key[0])
    await user.click(screen.getByRole('button', { name: /review refund/i }));
    await user.click(screen.getByRole('button', { name: /confirm & refund/i }));
    await waitFor(() =>
      expect(screen.getByRole('alert')).toHaveTextContent(/something went wrong on the server/i),
    );

    // 500 error kept key -> next retry reuses key[1] (key[2] === key[1])
    await user.click(screen.getByRole('button', { name: /retry refund/i }));
    await user.click(screen.getByRole('button', { name: /confirm & refund/i }));
    await waitFor(() =>
      expect(screen.getByRole('status')).toHaveTextContent(/refunded ₹100\.00/i),
    );

    expect(capturedKeys).toHaveLength(3);
    expect(capturedKeys[1]).not.toBe(capturedKeys[0]);
    expect(capturedKeys[2]).toBe(capturedKeys[1]);
  });

  it('prevents concurrent double-submission on TopupPage while request is in flight', async () => {
    const user = userEvent.setup();
    vi.mocked(walletApi.fetchWallet).mockResolvedValue({ balance: 0 });
    let resolveTopup!: (entry: EntryResponse) => void;
    vi.mocked(walletApi.createTopup).mockImplementationOnce(
      () =>
        new Promise<EntryResponse>((resolve) => {
          resolveTopup = resolve;
        }),
    );

    render(
      <MemoryRouter>
        <TopupPage />
      </MemoryRouter>,
    );

    await user.type(screen.getByLabelText(/amount \(inr\)/i), '50');
    const submitBtn = screen.getByRole('button', { name: /add funds/i });
    await user.click(submitBtn);
    await waitFor(() => expect(submitBtn).toBeDisabled());
    await user.click(submitBtn);
    expect(walletApi.createTopup).toHaveBeenCalledTimes(1);

    resolveTopup({ ...sampleSpend, id: 'ent_once', type: 'TOPUP', amount: 5000, memo: null });
    await waitFor(() =>
      expect(screen.getByRole('status')).toHaveTextContent(/added ₹50\.00/i),
    );
  });
});
