import { serverDate, serverTimeMs } from '../serverTime';

describe('serverTimeMs', () => {
  it('reads a zone-less API time as UTC', () => {
    expect(serverTimeMs('2026-12-20T20:34:04.875243144')).toBe(Date.UTC(2026, 11, 20, 20, 34, 4, 875));
    expect(serverTimeMs('2026-12-20T20:34')).toBe(Date.UTC(2026, 11, 20, 20, 34));
  });

  it('leaves a time that carries its zone alone', () => {
    expect(serverTimeMs('2026-12-20T22:34:00+02:00')).toBe(Date.UTC(2026, 11, 20, 20, 34));
    expect(serverTimeMs('2026-12-20T20:34:00Z')).toBe(Date.UTC(2026, 11, 20, 20, 34));
  });

  it('returns null for missing or unparseable values', () => {
    expect(serverTimeMs(undefined)).toBeNull();
    expect(serverTimeMs('')).toBeNull();
    expect(serverTimeMs('not a date')).toBeNull();
    expect(serverDate(null)).toBeNull();
  });

  it('shows 20:34 UTC as 22:34 in South Africa', () => {
    const date = serverDate('2026-12-20T20:34:04')!;
    expect(date.toLocaleTimeString('en-ZA', { hour: '2-digit', minute: '2-digit', timeZone: 'Africa/Johannesburg' }))
      .toBe('22:34');
  });
});
