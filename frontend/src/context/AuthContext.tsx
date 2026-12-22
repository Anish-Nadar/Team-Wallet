import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useState,
  type ReactNode,
} from 'react';
import { login as loginApi, signup as signupApi } from '../api/auth';
import {
  clearStoredToken,
  getStoredToken,
  registerUnauthorizedHandler,
  setStoredToken,
} from '../lib/apiClient';
import { decodeJwtClaims, isTokenExpired, type JwtSessionClaims } from '../lib/jwt';
import type { LoginRequest, SignupRequest } from '../types/api';

interface AuthContextValue {
  session: JwtSessionClaims | null;
  isAuthenticated: boolean;
  sessionMessage: string | null;
  login: (payload: LoginRequest) => Promise<void>;
  signup: (payload: SignupRequest) => Promise<void>;
  logout: (message?: string) => void;
  clearSessionMessage: () => void;
}

const AuthContext = createContext<AuthContextValue | null>(null);

function loadInitialSession(): { session: JwtSessionClaims | null; message: string | null } {
  const token = getStoredToken();
  if (!token) {
    return { session: null, message: null };
  }
  const claims = decodeJwtClaims(token);
  if (!claims) {
    clearStoredToken();
    return { session: null, message: 'Your session expired or is invalid. Please sign in again.' };
  }
  if (isTokenExpired(claims)) {
    clearStoredToken();
    return { session: null, message: 'Your session has expired. Please sign in again.' };
  }
  return { session: claims, message: null };
}

export function AuthProvider({ children }: { children: ReactNode }) {
  const [initialAuth] = useState(loadInitialSession);
  const [session, setSession] = useState<JwtSessionClaims | null>(initialAuth.session);
  const [sessionMessage, setSessionMessage] = useState<string | null>(initialAuth.message);

  const logout = useCallback((message?: string) => {
    clearStoredToken();
    setSession(null);
    setSessionMessage(message ?? null);
  }, []);

  const clearSessionMessage = useCallback(() => {
    setSessionMessage(null);
  }, []);

  const applyToken = useCallback((token: string) => {
    const claims = decodeJwtClaims(token);
    if (!claims) {
      clearStoredToken();
      throw new Error('Received an invalid authentication token from the server.');
    }
    setStoredToken(token);
    setSessionMessage(null);
    setSession(claims);
  }, []);

  const login = useCallback(
    async (payload: LoginRequest) => {
      const response = await loginApi({
        email: payload.email.trim().toLowerCase(),
        password: payload.password,
      });
      applyToken(response.token);
    },
    [applyToken],
  );

  const signup = useCallback(
    async (payload: SignupRequest) => {
      const response = await signupApi({
        businessName: payload.businessName.trim(),
        email: payload.email.trim().toLowerCase(),
        password: payload.password,
      });
      applyToken(response.token);
    },
    [applyToken],
  );

  useEffect(() => {
    registerUnauthorizedHandler(() => {
      setSession(null);
      setSessionMessage('Your session expired or is invalid. Please sign in again.');
    });
    return () => registerUnauthorizedHandler(null);
  }, []);

  useEffect(() => {
    if (!session || session.exp === null) {
      return;
    }
    const remainingMs = session.exp * 1000 - Date.now();
    if (remainingMs <= 0) {
      logout('Your session has expired. Please sign in again.');
      return;
    }
    const timeoutId = window.setTimeout(
      () => logout('Your session has expired. Please sign in again.'),
      Math.min(remainingMs, 2_147_483_647),
    );
    return () => window.clearTimeout(timeoutId);
  }, [session, logout]);

  const value = useMemo<AuthContextValue>(
    () => ({
      session,
      isAuthenticated: session !== null,
      sessionMessage,
      login,
      signup,
      logout,
      clearSessionMessage,
    }),
    [session, sessionMessage, login, signup, logout, clearSessionMessage],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext);
  if (!ctx) {
    throw new Error('useAuth must be used within AuthProvider');
  }
  return ctx;
}
