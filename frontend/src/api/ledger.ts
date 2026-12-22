import { apiClient } from '../lib/apiClient';
import type { EntryResponse, LedgerResponse, LedgerVerifyResponse } from '../types/api';

export async function fetchEntry(id: string): Promise<EntryResponse> {
  const { data } = await apiClient.get<EntryResponse>(`/api/entries/${encodeURIComponent(id)}`);
  return data;
}

export async function fetchLedger(day?: string): Promise<LedgerResponse> {
  const { data } = await apiClient.get<LedgerResponse>('/api/ledger', {
    params: day ? { day } : undefined,
  });
  return data;
}

export async function verifyLedger(day?: string): Promise<LedgerVerifyResponse> {
  const { data } = await apiClient.get<LedgerVerifyResponse>('/api/ledger/verify', {
    params: day ? { day } : undefined,
  });
  return data;
}

