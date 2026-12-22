import { describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { Link, MemoryRouter, Route, Routes } from 'react-router-dom';
import { VerifyLedgerPage } from '../pages/VerifyLedgerPage';
import { todayInIst } from '../lib/time';
import * as ledgerApi from '../api/ledger';

vi.mock('../api/ledger', () => ({
  fetchLedger: vi.fn(),
  verifyLedger: vi.fn(),
}));

describe('VerifyLedgerPage', () => {
  it('renders Verified state for an intact populated day chain', async () => {
    vi.mocked(ledgerApi.verifyLedger).mockResolvedValueOnce({
      day: '2026-12-21',
      ok: true,
      count: 2,
      lastDigest: 'c'.repeat(64),
      firstBadEntryId: null,
    });
    vi.mocked(ledgerApi.fetchLedger).mockResolvedValueOnce({
      day: '2026-12-21',
      entries: [
        {
          id: 'ent_1',
          type: 'TOPUP',
          amount: 100000,
          memo: null,
          refundOf: null,
          createdAt: '2026-12-21T05:00:00Z',
          day: '2026-12-21',
          seq: 1,
          previousDigest: '0'.repeat(64),
          digest: 'a'.repeat(64),
        },
        {
          id: 'ent_2',
          type: 'SPEND',
          amount: 25000,
          memo: 'Lunch',
          refundOf: null,
          createdAt: '2026-12-21T06:00:00Z',
          day: '2026-12-21',
          seq: 2,
          previousDigest: 'a'.repeat(64),
          digest: 'c'.repeat(64),
        },
      ],
    });

    render(
      <MemoryRouter initialEntries={['/verify?day=2026-12-21']}>
        <Routes>
          <Route path="/verify" element={<VerifyLedgerPage />} />
        </Routes>
      </MemoryRouter>,
    );

    await waitFor(() =>
      expect(screen.getByRole('heading', { name: 'Verified' })).toBeInTheDocument(),
    );
    expect(screen.getByText(/all 2 entries on 2026-12-21 match/i)).toBeInTheDocument();
    expect(screen.getByText('c'.repeat(64), { selector: 'p' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'ent_1' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'ent_2' })).toBeInTheDocument();
  });

  it('renders failure alert and highlights the first tampered entry', async () => {
    vi.mocked(ledgerApi.verifyLedger).mockResolvedValueOnce({
      day: '2026-12-21',
      ok: false,
      count: 1,
      lastDigest: 'f'.repeat(64),
      firstBadEntryId: 'ent_bad_99',
    });
    vi.mocked(ledgerApi.fetchLedger).mockResolvedValueOnce({
      day: '2026-12-21',
      entries: [
        {
          id: 'ent_bad_99',
          type: 'SPEND',
          amount: 25051,
          memo: 'Tampered',
          refundOf: null,
          createdAt: '2026-12-21T06:00:00Z',
          day: '2026-12-21',
          seq: 1,
          previousDigest: '0'.repeat(64),
          digest: 'f'.repeat(64),
        },
      ],
    });

    render(
      <MemoryRouter initialEntries={['/verify?day=2026-12-21']}>
        <Routes>
          <Route path="/verify" element={<VerifyLedgerPage />} />
        </Routes>
      </MemoryRouter>,
    );

    await waitFor(() =>
      expect(
        screen.getByRole('heading', { name: /broken at entry ent_bad_99/i }),
      ).toBeInTheDocument(),
    );
    expect(screen.getByText('First mismatch')).toBeInTheDocument();
  });

  it('resets day to today IST when navigating from /verify?day=... to /verify', async () => {
    const user = userEvent.setup();
    const today = todayInIst();
    vi.mocked(ledgerApi.verifyLedger).mockImplementation(async (d) => ({
      day: d ?? today,
      ok: true,
      count: 0,
      lastDigest: '0'.repeat(64),
      firstBadEntryId: null,
    }));
    vi.mocked(ledgerApi.fetchLedger).mockImplementation(async (d) => ({
      day: d ?? today,
      entries: [],
    }));

    render(
      <MemoryRouter initialEntries={['/verify?day=2026-12-19']}>
        <Link to="/verify">Reset to today</Link>
        <Routes>
          <Route path="/verify" element={<VerifyLedgerPage />} />
        </Routes>
      </MemoryRouter>,
    );

    await waitFor(() => expect(ledgerApi.verifyLedger).toHaveBeenCalledWith('2026-12-19'));
    await user.click(screen.getByRole('link', { name: 'Reset to today' }));
    await waitFor(() => expect(ledgerApi.verifyLedger).toHaveBeenCalledWith(today));
  });
});
