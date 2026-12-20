/**
 * Timestamps from the API, read as the moments they are.
 *
 * <p>The backend stores times as Java LocalDateTime: an ISO string with no zone, such as
 * "2026-12-20T20:34:04.875". It runs on AWS Lambda, whose clock is UTC, so that string is a UTC
 * time. The browser reads a zone-less date-time as local time, which put every time on screen two
 * hours behind in South Africa. A zone-less date-time is therefore read as UTC here. Strings that
 * already carry a zone ("Z" or "+02:00"), and date-only strings, are left as they are.
 */
const ZONELESS_DATE_TIME = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(:\d{2}(\.\d+)?)?$/;

/** Milliseconds since the epoch, or null when the value is missing or unparseable. */
export function serverTimeMs(value?: string | null): number | null {
  if (!value) return null;
  const text = value.trim();
  const ms = new Date(ZONELESS_DATE_TIME.test(text) ? `${text}Z` : text).getTime();
  return Number.isFinite(ms) ? ms : null;
}

/** A Date for an API timestamp, or null when it is missing or unparseable. */
export function serverDate(value?: string | null): Date | null {
  const ms = serverTimeMs(value);
  return ms === null ? null : new Date(ms);
}
