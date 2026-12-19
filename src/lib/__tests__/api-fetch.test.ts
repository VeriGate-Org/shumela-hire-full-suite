/**
 * A session lookup that resolves without tokens one moment before AuthContext's own check
 * says "authenticated" sends an unauthenticated request that the backend correctly 401s —
 * found by driving a real login + notification-bell fetch against Dev. One short, bounded
 * retry inside getAuthToken() absorbs that window.
 */

const fetchAuthSessionMock = jest.fn();

jest.mock('aws-amplify/auth', () => ({
  fetchAuthSession: (...args: unknown[]) => fetchAuthSessionMock(...args),
}));

describe('apiFetch auth token resolution', () => {
  const originalFetch = global.fetch;

  beforeEach(() => {
    jest.resetModules();
    fetchAuthSessionMock.mockReset();
    global.fetch = jest.fn().mockResolvedValue({ ok: true, status: 200, json: async () => ({}) });
  });

  afterAll(() => {
    global.fetch = originalFetch;
  });

  it('retries once when the first session lookup resolves without a token, and uses it', async () => {
    fetchAuthSessionMock
      .mockResolvedValueOnce({ tokens: undefined })
      .mockResolvedValueOnce({ tokens: { idToken: { toString: () => 'retried-token' } } });

    const { apiFetch } = await import('../api-fetch');
    await apiFetch('/api/notifications');

    expect(fetchAuthSessionMock).toHaveBeenCalledTimes(2);
    const [, init] = (global.fetch as jest.Mock).mock.calls[0];
    expect(init.headers['Authorization']).toBe('Bearer retried-token');
  });

  it('does not retry when the first session lookup already has a token', async () => {
    fetchAuthSessionMock.mockResolvedValueOnce({
      tokens: { idToken: { toString: () => 'first-try-token' } },
    });

    const { apiFetch } = await import('../api-fetch');
    await apiFetch('/api/job-profiles');

    expect(fetchAuthSessionMock).toHaveBeenCalledTimes(1);
    const [, init] = (global.fetch as jest.Mock).mock.calls[0];
    expect(init.headers['Authorization']).toBe('Bearer first-try-token');
  });

  it('falls back to sessionStorage when both attempts yield no token', async () => {
    fetchAuthSessionMock
      .mockResolvedValueOnce({ tokens: undefined })
      .mockResolvedValueOnce({ tokens: undefined });
    sessionStorage.setItem('jwt_token', 'fallback-token');

    const { apiFetch } = await import('../api-fetch');
    await apiFetch('/api/job-profiles');

    expect(fetchAuthSessionMock).toHaveBeenCalledTimes(2);
    const [, init] = (global.fetch as jest.Mock).mock.calls[0];
    expect(init.headers['Authorization']).toBe('Bearer fallback-token');

    sessionStorage.removeItem('jwt_token');
  });

  it('sends no Authorization header when every source comes up empty', async () => {
    fetchAuthSessionMock
      .mockResolvedValueOnce({ tokens: undefined })
      .mockResolvedValueOnce({ tokens: undefined });

    const { apiFetch } = await import('../api-fetch');
    await apiFetch('/api/job-profiles');

    const [, init] = (global.fetch as jest.Mock).mock.calls[0];
    expect(init.headers['Authorization']).toBeUndefined();
  });
});
