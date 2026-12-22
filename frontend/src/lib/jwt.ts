export interface JwtSessionClaims {
  userId: string;
  businessId: string;
  email: string;
  exp: number | null;
}

/**
 * Decodes JWT payload strictly for client-side display and proactive expiry checks.
 * Cryptographic verification and tenant authorization are always enforced by the backend.
 */
export function decodeJwtClaims(token: string): JwtSessionClaims | null {
  try {
    const parts = token.split('.');
    if (parts.length !== 3) {
      return null;
    }
    const base64 = parts[1].replace(/-/g, '+').replace(/_/g, '/');
    const padded = base64.padEnd(base64.length + ((4 - (base64.length % 4)) % 4), '=');
    const json = atob(padded);
    const payload = JSON.parse(json) as Record<string, unknown>;

    const userId = typeof payload.userId === 'string' ? payload.userId : null;
    const businessId = typeof payload.businessId === 'string' ? payload.businessId : null;
    const email = typeof payload.email === 'string' ? payload.email : null;
    const exp = typeof payload.exp === 'number' ? payload.exp : null;

    if (!userId || !businessId || !email) {
      return null;
    }
    return { userId, businessId, email, exp };
  } catch {
    return null;
  }
}

export function isTokenExpired(claims: JwtSessionClaims, nowMs: number = Date.now()): boolean {
  if (claims.exp === null) {
    return false;
  }
  return claims.exp * 1000 <= nowMs;
}
