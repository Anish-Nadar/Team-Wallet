import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom';
import { AuthProvider } from './context/AuthContext';
import { ProtectedRoute } from './components/ProtectedRoute';
import { AppLayout } from './components/AppLayout';
import { LoginPage } from './pages/LoginPage';
import { SignupPage } from './pages/SignupPage';
import { DashboardPage } from './pages/DashboardPage';
import { TopupPage } from './pages/TopupPage';
import { SpendPage } from './pages/SpendPage';
import { LedgerPage } from './pages/LedgerPage';
import { EntryDetailPage } from './pages/EntryDetailPage';
import { RefundPage } from './pages/RefundPage';
import { VerifyLedgerPage } from './pages/VerifyLedgerPage';

export default function App() {
  return (
    <BrowserRouter>
      <AuthProvider>
        <Routes>
          <Route path="/login" element={<LoginPage />} />
          <Route path="/signup" element={<SignupPage />} />

          <Route element={<ProtectedRoute />}>
            <Route element={<AppLayout />}>
              <Route path="/" element={<Navigate to="/dashboard" replace />} />
              <Route path="/dashboard" element={<DashboardPage />} />
              <Route path="/topup" element={<TopupPage />} />
              <Route path="/spend" element={<SpendPage />} />
              <Route path="/ledger" element={<LedgerPage />} />
              <Route path="/entries/:id" element={<EntryDetailPage />} />
              <Route path="/refunds/:spendId" element={<RefundPage />} />
              <Route path="/verify" element={<VerifyLedgerPage />} />
            </Route>
          </Route>

          <Route path="*" element={<Navigate to="/dashboard" replace />} />
        </Routes>
      </AuthProvider>
    </BrowserRouter>
  );
}
