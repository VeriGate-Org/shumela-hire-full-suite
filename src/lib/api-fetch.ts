import { getTenantSubdomain } from '@/lib/tenant-utils';

const API_BASE_URL = process.env.NEXT_PUBLIC_API_URL ?? '';

// Amplify's fetchAuthSession() can hang indefinitely (e.g. a stuck internal
// token-refresh lock) instead of resolving or rejecting. Since every apiFetch
// call — including unauthenticated ones like tenant resolution — awaits this
// first, an unbounded hang here freezes the entire app (isLoading stuck true
// forever). Bound it so a stuck session lookup degrades to the cached token
// instead of hanging the whole page.
const AUTH_SESSION_TIMEOUT_MS = 5000;

/** Races a promise against a timeout so a hung dependency can't stall the caller forever. */
export function withTimeout<T>(promise: Promise<T>, ms: number, message = 'operation timed out'): Promise<T> {
  return Promise.race([
    promise,
    new Promise<T>((_, reject) => setTimeout(() => reject(new Error(message)), ms)),
  ]);
}

async function fetchSessionToken(): Promise<string | null> {
  try {
    const { fetchAuthSession } = await import('aws-amplify/auth');
    const session = await withTimeout(
      fetchAuthSession({ forceRefresh: false }),
      AUTH_SESSION_TIMEOUT_MS,
      'auth session timed out',
    );
    // Prefer ID token because it reliably carries role/group and tenant claims
    // consumed by backend authorization and tenant resolution.
    return session.tokens?.idToken?.toString()
      || session.tokens?.accessToken?.toString()
      || null;
  } catch (err: unknown) {
    // Only swallow "Cognito not configured" style errors.
    // Log auth session failures so expired/invalid tokens are visible.
    const message = err instanceof Error ? err.message : String(err);
    if (!message.includes('Auth') || !message.includes('configured')) {
      console.warn('Failed to retrieve auth session:', message);
    }
    return null;
  }
}

/** Gap between the first failed session lookup and the one retry below. */
const AUTH_SESSION_RETRY_DELAY_MS = 300;

async function getAuthToken(): Promise<string | null> {
  let token = await fetchSessionToken();
  if (!token) {
    // AuthContext's own session check can resolve "authenticated" a moment before this
    // independent fetchAuthSession() call has tokens ready — a caller gated on isAuthenticated
    // (e.g. NotificationCenter) can fire here while this is still mid-race, silently sending an
    // unauthenticated request that the backend then (correctly) rejects with a 401. One short,
    // bounded retry absorbs that window instead of giving up immediately.
    await new Promise((resolve) => setTimeout(resolve, AUTH_SESSION_RETRY_DELAY_MS));
    token = await fetchSessionToken();
  }
  if (token) return token;

  if (typeof window !== 'undefined') {
    return sessionStorage.getItem('jwt_token');
  }
  return null;
}

/**
 * Fetch wrapper that resolves relative API paths to the backend URL
 * and includes auth + tenant headers.
 */
export async function apiFetch(path: string, init?: RequestInit): Promise<Response> {
  const url = path.startsWith('http') ? path : `${API_BASE_URL}${path}`;

  const token = await getAuthToken();
  const tenantSubdomain = getTenantSubdomain();
  const isFormData = typeof FormData !== 'undefined' && init?.body instanceof FormData;
  const headers: Record<string, string> = {
    // Let the browser set Content-Type (with boundary) for FormData uploads
    ...(isFormData ? {} : { 'Content-Type': 'application/json' }),
    ...(init?.headers as Record<string, string> || {}),
  };

  if (token) {
    headers['Authorization'] = `Bearer ${token}`;
  }

  // Inject tenant header if not already set
  if (!headers['X-Tenant-Id']) {
    headers['X-Tenant-Id'] = tenantSubdomain;
  }

  return fetch(url, { ...init, headers });
}

/**
 * Pulls the human-readable reason out of a failed response.
 *
 * The API refuses business rules with a body — `{ message }` from ErrorResponse, or
 * `{ error, message }` from the global handler. Showing the user `HTTP 400` when the server has
 * just explained itself makes an enforced rule look like a broken screen. Falls back to the raw
 * body, then to the status, so there is always something to show.
 */
export async function refusalMessage(response: Response): Promise<string> {
  const body = await response.text().catch(() => '');
  if (body) {
    try {
      const parsed = JSON.parse(body);
      const message = parsed?.message ?? parsed?.error;
      if (typeof message === 'string' && message.trim()) {
        return message;
      }
    } catch {
      // Not JSON — the raw body is still more use than the status code.
      return body;
    }
  }
  return `HTTP ${response.status}`;
}

/**
 * Like apiFetch but parses JSON and throws on non-2xx responses.
 */
export async function apiFetchJson<T = unknown>(path: string, init?: RequestInit): Promise<T> {
  const res = await apiFetch(path, init);
  if (!res.ok) {
    const message = await res.text().catch(() => res.statusText);
    throw new Error(`${res.status}: ${message}`);
  }
  return res.json() as Promise<T>;
}
