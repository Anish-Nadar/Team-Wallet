import { useState } from 'react';
import { describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { AuthProvider } from '../context/AuthContext';
import { LoginPage } from '../pages/LoginPage';
import { SignupPage } from '../pages/SignupPage';
import { TopupPage } from '../pages/TopupPage';
import { SpendPage } from '../pages/SpendPage';
import { ConfirmModal } from '../components/ConfirmModal';
import * as walletApi from '../api/wallet';

vi.mock('../api/wallet', () => ({
  fetchWallet: vi.fn().mockResolvedValue({ balance: 50000 }),
  createTopup: vi.fn(),
  createSpend: vi.fn(),
  createRefund: vi.fn(),
}));

describe('form validation and aria-describedby linkage', () => {
  it('validates login fields and connects errors with aria-describedby', async () => {
    const user = userEvent.setup();
    render(
      <MemoryRouter>
        <AuthProvider>
          <LoginPage />
        </AuthProvider>
      </MemoryRouter>,
    );

    await user.click(screen.getByRole('button', { name: /sign in/i }));

    const emailInput = screen.getByLabelText(/email address/i);
    const passwordInput = screen.getByLabelText(/^password$/i);
    await waitFor(() => {
      expect(emailInput).toHaveAttribute('aria-invalid', 'true');
      expect(passwordInput).toHaveAttribute('aria-invalid', 'true');
    });
    expect(emailInput).toHaveAccessibleDescription('Email is required');
    expect(passwordInput).toHaveAccessibleDescription('Password is required');

    await user.type(emailInput, 'not-an-email');
    await user.click(screen.getByRole('button', { name: /sign in/i }));
    await waitFor(() =>
      expect(emailInput).toHaveAccessibleDescription('Enter a valid email address'),
    );
  });

  it('validates signup business name, short password, and >72 UTF-8 byte password', async () => {
    const user = userEvent.setup();
    render(
      <MemoryRouter>
        <AuthProvider>
          <SignupPage />
        </AuthProvider>
      </MemoryRouter>,
    );

    await user.type(screen.getByLabelText(/work email/i), 'owner@acme.test');
    await user.type(screen.getByLabelText(/^password$/i), 'short');
    await user.click(screen.getByRole('button', { name: /create account/i }));

    await waitFor(() => {
      expect(screen.getByLabelText(/business name/i)).toHaveAccessibleDescription(
        'Business name is required',
      );
      expect(screen.getByLabelText(/^password$/i)).toHaveAccessibleDescription(
        'Password must be at least 8 characters',
      );
    });

    await user.clear(screen.getByLabelText(/^password$/i));
    await user.type(screen.getByLabelText(/^password$/i), 'a'.repeat(73));
    await user.click(screen.getByRole('button', { name: /create account/i }));
    await waitFor(() => {
      expect(screen.getByLabelText(/^password$/i)).toHaveAccessibleDescription(
        'Password must be at most 72 UTF-8 bytes',
      );
    });

    await user.clear(screen.getByLabelText(/^password$/i));
    await user.type(screen.getByLabelText(/^password$/i), '        ');
    await user.click(screen.getByRole('button', { name: /create account/i }));
    await waitFor(() => {
      expect(screen.getByLabelText(/^password$/i)).toHaveAccessibleDescription(
        'Password cannot be only spaces',
      );
    });
  });

  it('validates TopupPage amount bounds and SpendPage memo max length', async () => {
    const user = userEvent.setup();
    const { unmount } = render(
      <MemoryRouter>
        <TopupPage />
      </MemoryRouter>,
    );

    await user.type(screen.getByLabelText(/amount \(inr\)/i), '0');
    await user.click(screen.getByRole('button', { name: /add funds/i }));
    await waitFor(() =>
      expect(screen.getByLabelText(/amount \(inr\)/i)).toHaveAccessibleDescription(
        /between ₹0\.01 and ₹1,00,000\.00/i,
      ),
    );
    await user.clear(screen.getByLabelText(/amount \(inr\)/i));
    await user.type(screen.getByLabelText(/amount \(inr\)/i), '100000.01');
    await user.click(screen.getByRole('button', { name: /add funds/i }));
    await waitFor(() =>
      expect(screen.getByLabelText(/amount \(inr\)/i)).toHaveAccessibleDescription(
        /between ₹0\.01 and ₹1,00,000\.00/i,
      ),
    );
    expect(walletApi.createTopup).not.toHaveBeenCalled();
    unmount();

    render(
      <MemoryRouter>
        <SpendPage />
      </MemoryRouter>,
    );

    await user.type(screen.getByLabelText(/amount \(inr\)/i), '10');
    await user.type(screen.getByLabelText(/memo/i), 'x'.repeat(141));
    await user.click(screen.getByRole('button', { name: /review spend/i }));
    await waitFor(() =>
      expect(screen.getByLabelText(/memo/i)).toHaveAccessibleDescription(
        'Memo must be at most 140 characters',
      ),
    );
    expect(walletApi.createSpend).not.toHaveBeenCalled();
  });
});

describe('ConfirmModal accessibility and behavior', () => {
  it('focuses Cancel on open, closes on Escape when idle, restores focus, and ignores Escape when busy', async () => {
    const user = userEvent.setup();
    const onConfirm = vi.fn();

    function ModalHarness({ isBusy = false }: { isBusy?: boolean }) {
      const [open, setOpen] = useState(false);
      return (
        <div>
          <button type="button" onClick={() => setOpen(true)}>
            Open Dialog
          </button>
          <ConfirmModal
            open={open}
            title="Confirm spend"
            description="Review before submitting."
            confirmLabel="Confirm & spend"
            confirmTone="danger"
            isBusy={isBusy}
            details={[
              { label: 'Amount', value: '₹100.00' },
              { label: 'Idempotency-Key', value: 'key-123', mono: true },
            ]}
            onConfirm={onConfirm}
            onCancel={() => setOpen(false)}
          />
        </div>
      );
    }

    const { rerender } = render(<ModalHarness />);
    const trigger = screen.getByRole('button', { name: 'Open Dialog' });
    await user.click(trigger);

    const dialog = screen.getByRole('dialog', { name: 'Confirm spend' });
    expect(dialog).toHaveAttribute('aria-describedby');
    const cancelBtn = screen.getByRole('button', { name: 'Cancel' });
    expect(cancelBtn).toHaveFocus();

    // Tab cycles inside the modal (Cancel -> Confirm -> Close -> Cancel)
    await user.tab();
    expect(screen.getByRole('button', { name: 'Confirm & spend' })).toHaveFocus();
    await user.tab();
    expect(screen.getByRole('button', { name: 'Close confirmation dialog' })).toHaveFocus();
    await user.tab();
    expect(cancelBtn).toHaveFocus();

    // Escape closes and restores focus to trigger
    await user.keyboard('{Escape}');
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    expect(trigger).toHaveFocus();

    // Busy modal ignores Escape and disables action buttons
    rerender(<ModalHarness isBusy />);
    await user.click(trigger);
    expect(screen.getByRole('button', { name: 'Cancel' })).toBeDisabled();
    expect(screen.getByRole('button', { name: /confirm & spend/i })).toBeDisabled();
    await user.keyboard('{Escape}');
    expect(screen.getByRole('dialog', { name: 'Confirm spend' })).toBeInTheDocument();
  });
});
