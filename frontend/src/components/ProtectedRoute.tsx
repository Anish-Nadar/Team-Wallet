import { Navigate, Outlet } from 'react-router-dom';
import { useAuth } from '../context/AuthContext';

export function ProtectedRoute() {
  const { isAuthenticated, session } = useAuth();
  if (!isAuthenticated || !session) {
    return <Navigate to="/login" replace />;
  }
  // Keying by businessId forces a full subtree remount when switching tenants,
  // ensuring zero stale data from a previous business can appear even for one frame.
  return <Outlet key={session.businessId} />;
}
