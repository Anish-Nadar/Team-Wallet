import { apiClient } from '../lib/apiClient';
import type {
  EntryResponse,
  RefundRequest,
  SpendRequest,
  TopupRequest,
  WalletResponse,
} from '../types/api';

export async function fetchWallet(): Promise<WalletResponse> {
  const { data } = await apiClient.get<WalletResponse>('/api/wallet');
  return data;
}

export async function createTopup(
  payload: TopupRequest,
  idempotencyKey: string,
): Promise<EntryResponse> {
  const { data } = await apiClient.post<EntryResponse>('/api/topups', payload, {
    headers: { 'Idempotency-Key': idempotencyKey },
  });
  return data;
}

export async function createSpend(
  payload: SpendRequest,
  idempotencyKey: string,
): Promise<EntryResponse> {
  const { data } = await apiClient.post<EntryResponse>('/api/spends', payload, {
    headers: { 'Idempotency-Key': idempotencyKey },
  });
  return data;
}

export async function createRefund(
  spendId: string,
  payload: RefundRequest,
  idempotencyKey: string,
): Promise<EntryResponse> {
  const { data } = await apiClient.post<EntryResponse>(
    `/api/spends/${encodeURIComponent(spendId)}/refunds`,
    payload,
    {
      headers: { 'Idempotency-Key': idempotencyKey },
    },
  );
  return data;
}
