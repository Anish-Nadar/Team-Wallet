import { describe, expect, it, vi } from 'vitest';
import { act, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { AuthProvider, useAuth } from '../context/AuthContext';
import { ProtectedRoute } from '../components/ProtectedRoute';
import { getStoredToken, setStoredToken } from '../lib/apiClient';
import * as authApi from '../api/auth';

vi.mock('../api/auth', () => ({
  login: vi.fn(),
  signup: vi.fn(),
  checkHealth: vi.fn(),
}));

function makeJwt(claims: Record<string, unknown>): string {
  const encode = (obj: Record<string, unknown>) =>
    btoa(JSON.stringify(obj)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
  return `${encode({ alg: 'HS256', typ: 'JWT' })}.${encode(claims)}.sig`;
}

function futureExp(offsetSeconds = 3600): number {
  return Math.floor(Date.now() / 1000) + offsetSeconds;
}

function SessionConsumer() {
  const { session, isAuthenticated, sessionMessage, login, signup, logout } = useAuth();
  return (
    <div>
      <p data-testid="auth-state">{isAuthenticated ? 'authenticated' : 'guest'}</p>
      <p data-testid="business-id">{session?.businessId ?? 'none'}</p>
      <p data-testid="session-message">{sessionMessage ?? 'none'}</p>
      <button
        type="button"
        onClick={() => void login({ email: 'alice@acme.test', password: 'Password123!' })}
      >
        Do Login
      </button>
      <button
        type="button"
        onClick={() =>
          void signup({
            businessName: 'Beta Labs',
            email: 'bob@beta.test',
            password: 'Password456!',
          })
        }
      >
        Do Signup
      </button>
      <button type="button" onClick={() => logout('Signed out manually')}>
        Do Logout
      </button>
    </div>
  );
}

describe('AuthContext', () => {
  it('supports login, signup, and logout while updating sessionStorage', async () => {
    const user = userEvent.setup();
    vi.mocked(authApi.login).mockResolvedValueOnce({
      token: makeJwt({
        userId: 'u1',
        businessId: 'biz_a',
        email: 'alice@acme.test',
        exp: futureExp(),
      }),
    });
    vi.mocked(authApi.signup).mockResolvedValueOnce({
      token: makeJwt({
        userId: 'u2',
        businessId: 'biz_b',
        email: 'bob@beta.test',
        exp: futureExp(),
      }),
      businessId: 'biz_b',
      userId: 'u2',
    });

    render(
      <AuthProvider>
        <SessionConsumer />
      </AuthProvider>,
    );

    expect(screen.getByTestId('auth-state')).toHaveTextContent('guest');

    await user.click(screen.getByRole('button', { name: 'Do Login' }));
    await waitFor(() => expect(screen.getByTestId('business-id')).toHaveTextContent('biz_a'));
    expect(getStoredToken()).not.toBeNull();

    await user.click(screen.getByRole('button', { name: 'Do Signup' }));
    await waitFor(() => expect(screen.getByTestId('business-id')).toHaveTextContent('biz_b'));

    await user.click(screen.getByRole('button', { name: 'Do Logout' }));
    expect(screen.getByTestId('auth-state')).toHaveTextContent('guest');
    expect(screen.getByTestId('session-message')).toHaveTextContent('Signed out manually');
    expect(getStoredToken()).toBeNull();
  });

  it('clears an already-expired token on startup and sets an expiration message', () => {
    setStoredToken(
      makeJwt({
        userId: 'u1',
        businessId: 'biz_old',
        email: 'old@acme.test',
        exp: Math.floor(Date.now() / 1000) - 60,
      }),
    );

    render(
      <AuthProvider>
        <SessionConsumer />
      </AuthProvider>,
    );

    expect(screen.getByTestId('auth-state')).toHaveTextContent('guest');
    expect(screen.getByTestId('session-message')).toHaveTextContent(/expired/i);
    expect(getStoredToken()).toBeNull();
  });

  it('auto-logs out when the token expiry timer fires', () => {
    vi.useFakeTimers();
    try {
      setStoredToken(
        makeJwt({
          userId: 'u1',
          businessId: 'biz_soon',
          email: 'soon@acme.test',
          exp: Math.floor(Date.now() / 1000) + 5,
        }),
      );

      render(
        <AuthProvider>
          <SessionConsumer />
        </AuthProvider>,
      );

      expect(screen.getByTestId('auth-state')).toHaveTextContent('authenticated');
      act(() => {
        vi.advanceTimersByTime(5_100);
      });
      expect(screen.getByTestId('auth-state')).toHaveTextContent('guest');
      expect(screen.getByTestId('session-message')).toHaveTextContent(/expired/i);
    } finally {
      vi.useRealTimers();
    }
  });
});

describe('ProtectedRoute', () => {
  it('redirects unauthenticated users to /login', () => {
    render(
      <MemoryRouter initialEntries={['/dashboard']}>
        <AuthProvider>
          <Routes>
            <Route path="/login" element={<p>Login Screen</p>} />
            <Route element={<ProtectedRoute />}>
              <Route path="/dashboard" element={<p>Secret Dashboard</p>} />
            </Route>
          </Routes>
        </AuthProvider>
      </MemoryRouter>,
    );

    expect(screen.getByText('Login Screen')).toBeInTheDocument();
    expect(screen.queryByText('Secret Dashboard')).not.toBeInTheDocument();
  });

  it('remounts protected subtree when switching tenants (businessId)', async () => {
    const user = userEvent.setup();
    const mountSpy = vi.fn();

    function TenantProbe() {
      const { session, login } = useAuth();
      mountSpy(session?.businessId);
      return (
        <button
          type="button"
          onClick={() => void login({ email: 'bob@beta.test', password: 'Password456!' })}
        >
          Switch Tenant ({session?.businessId})
        </button>
      );
    }

    setStoredToken(
      makeJwt({
        userId: 'u1',
        businessId: 'biz_one',
        email: 'a@one.test',
        exp: futureExp(),
      }),
    );

    vi.mocked(authApi.login).mockResolvedValueOnce({
      token: makeJwt({
        userId: 'u2',
        businessId: 'biz_two',
        email: 'bob@beta.test',
        exp: futureExp(),
      }),
    });

    render(
      <MemoryRouter initialEntries={['/dashboard']}>
        <AuthProvider>
          <Routes>
            <Route path="/login" element={<p>Login</p>} />
            <Route element={<ProtectedRoute />}>
              <Route path="/dashboard" element={<TenantProbe />} />
            </Route>
          </Routes>
        </AuthProvider>
      </MemoryRouter>,
    );

    expect(screen.getByRole('button', { name: /biz_one/i })).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: /biz_one/i }));
    await waitFor(() =>
      expect(screen.getByRole('button', { name: /biz_two/i })).toBeInTheDocument(),
    );
    expect(mountSpy).toHaveBeenCalledWith('biz_one');
    expect(mountSpy).toHaveBeenCalledWith('biz_two');
  });
});
