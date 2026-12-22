import { apiFetch, refusalMessage } from '@/lib/api-fetch';

// Cache applicant ID to avoid repeated lookups
let cachedApplicantId: string | null = null;
let cachedEmail: string | null = null;

/**
 * The signed-in user's own applicant record.
 *
 * <p>This used to search the whole applicant list for the caller's email address
 * (`/api/applicants?search=<email>`), which is the only reason candidates and employees had access
 * to that endpoint — and therefore to every other candidate's name, email, phone, address and
 * document list. `/api/applicants/me` resolves the record from the token and takes no parameter,
 * so it cannot be pointed at anyone else.
 *
 * <p>Returns null when the caller has no applicant record yet, which is the ordinary state of
 * someone who has signed up but not applied. A 404 is that answer, not a failure.
 */
export async function getMyApplicant() {
  const response = await apiFetch('/api/applicants/me');
  if (response.status === 404) return null;
  if (!response.ok) throw new Error(`Failed to find applicant: HTTP ${response.status}`);
  return response.json();
}

export async function getApplicantId(email: string): Promise<string | null> {
  // The email is still the cache key — it identifies which signed-in user the cached id belongs to,
  // so switching accounts in one session cannot serve the previous user's applicant id.
  if (cachedApplicantId && cachedEmail === email) return cachedApplicantId;
  const applicant = await getMyApplicant();
  if (applicant) {
    cachedApplicantId = applicant.id;
    cachedEmail = email;
  }
  return applicant?.id || null;
}

export async function getApplicant(applicantId: string) {
  const response = await apiFetch(`/api/applicants/${applicantId}`);
  if (!response.ok) throw new Error(`Failed to fetch applicant: HTTP ${response.status}`);
  return response.json();
}

/**
 * Save this candidate's own employment-equity answers.
 *
 * <p><b>The whole record goes back, not a patch.</b> {@code ApplicantService.updateApplicant}
 * assigns every field from the request — {@code applicant.setName(request.getName())} and so on —
 * so a body carrying only the demographic fields would blank the person's name, email and address.
 * The loaded record is merged with the change and sent complete.
 *
 * <p>The identity number is left exactly as it arrived. It comes back masked, and the service
 * refuses a masked value rather than writing the mask over the real one.
 *
 * @param loaded the applicant as most recently fetched
 * @param change the employment-equity fields to replace
 */
export async function updateMyDemographics(
  applicantId: string,
  loaded: Record<string, unknown>,
  change: {
    gender?: string;
    race?: string;
    disabilityStatus?: string;
    citizenshipStatus?: string;
    demographicsConsent?: boolean;
  },
) {
  const response = await apiFetch(`/api/applicants/${applicantId}`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ ...loaded, ...change }),
  });
  if (!response.ok) throw new Error(`Failed to save: HTTP ${response.status}`);
  return response.json();
}

/**
 * Save changes to your own applicant record — experience, education, skills or anything else on it.
 *
 * <p>Same rule as {@link updateMyDemographics}: the update endpoint assigns every field from the
 * request, so the whole record as loaded goes back with the change laid over it.
 */
export async function updateMyProfile(
  applicantId: string,
  loaded: Record<string, unknown>,
  change: Record<string, unknown>,
) {
  const response = await apiFetch(`/api/applicants/${applicantId}`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ ...loaded, ...change }),
  });
  if (!response.ok) throw new Error(await refusalMessage(response));
  return response.json();
}

/** Upload a document to your own profile. The server accepts PDF and Word files up to 10 MB. */
export async function uploadMyDocument(applicantId: string, type: string, file: File) {
  const body = new FormData();
  body.append('file', file);
  body.append('type', type);
  const response = await apiFetch(`/api/applicants/${applicantId}/documents`, { method: 'POST', body });
  if (!response.ok) throw new Error(await refusalMessage(response));
  return response.json();
}

export async function deleteMyDocument(applicantId: string, documentId: string) {
  const response = await apiFetch(`/api/applicants/${applicantId}/documents/${documentId}`, { method: 'DELETE' });
  if (!response.ok) throw new Error(await refusalMessage(response));
}

/** The file itself, for opening in a new tab or saving. */
export async function downloadMyDocument(applicantId: string, documentId: string): Promise<Blob> {
  const response = await apiFetch(`/api/applicants/${applicantId}/documents/${documentId}/download`);
  if (!response.ok) throw new Error(await refusalMessage(response));
  return response.blob();
}

/**
 * Ask for your own data to be erased, under POPIA s24.
 *
 * <p>The staff endpoint takes the requester's name and email as parameters, because staff log
 * requests on behalf of other people. This one takes neither — the server reads who is asking from
 * the token, so nobody can raise an erasure request against somebody else's record.
 *
 * <p>Withdrawing consent and asking for erasure are different acts: the first stops the answers
 * being used in reporting, the second asks for them to be removed. The profile offers both.
 */
export async function requestOwnErasure(description: string) {
  const params = new URLSearchParams({ requestType: 'ERASURE', description });
  const response = await apiFetch(`/api/compliance/popia/dsar/mine?${params}`, { method: 'POST' });
  if (!response.ok) throw new Error(`Failed to raise the request: HTTP ${response.status}`);
  return response.json();
}

export async function getDocuments(applicantId: string) {
  const response = await apiFetch(`/api/applicants/${applicantId}/documents`);
  if (!response.ok) throw new Error(`Failed to fetch documents: HTTP ${response.status}`);
  const result = await response.json();
  return result.content || result.data || result || [];
}

export async function getApplications(applicantId: string) {
  const response = await apiFetch(`/api/applications/applicant/${applicantId}`);
  if (!response.ok) throw new Error(`Failed to fetch applications: HTTP ${response.status}`);
  const result = await response.json();
  return result.content || result.data || result || [];
}

export async function getInterviewsForApplication(applicationId: string) {
  const response = await apiFetch(`/api/interviews/application/${applicationId}`);
  if (!response.ok) throw new Error(`Failed to fetch interviews: HTTP ${response.status}`);
  const result = await response.json();
  return result.content || result.data || result || [];
}

export async function getOffersForApplication(applicationId: string) {
  const response = await apiFetch(`/api/offers/applications/${applicationId}`);
  if (!response.ok) throw new Error(`Failed to fetch offers: HTTP ${response.status}`);
  const result = await response.json();
  return result.content || result.data || result || [];
}

export async function getOffersForApplicant(applicantId: string) {
  const response = await apiFetch(`/api/offers/applicant/${applicantId}`);
  if (!response.ok) throw new Error(`Failed to fetch offers: HTTP ${response.status}`);
  const result = await response.json();
  return result.content || result.data || result || [];
}

export interface MyDashboardData {
  /** Newest first. */
  applications: any[];
  /** Booked and still to come, soonest first. Null when they could not be read. */
  upcomingInterviews: any[] | null;
  /** Null when they could not be read. */
  offers: any[] | null;
}

/**
 * Applicant- and Employee-dashboard summary: the caller's own applications
 * plus their scheduled interviews across all of them.
 *
 * Deliberately does NOT use GET /api/applications or GET /api/interviews —
 * those are staff-only search endpoints (no self-service role has ever had
 * access, including Applicant) and 403 for a signed-in candidate. The
 * correct self-service path is applicant-id -> their applications ->
 * per-application interviews, via the endpoints actually opened up for
 * APPLICANT/EMPLOYEE.
 */
export async function getMyDashboardData(email: string): Promise<MyDashboardData> {
  const applicantId = await getApplicantId(email);
  if (!applicantId) return { applications: [], upcomingInterviews: [], offers: [] };

  const [applications, offers] = await Promise.all([
    getApplications(applicantId) as Promise<any[]>,
    (getOffersForApplicant(applicantId) as Promise<any[]>).catch(() => null),
  ]);
  applications.sort((a, b) => String(b.submittedAt ?? '').localeCompare(String(a.submittedAt ?? '')));

  const interviews: any[] | null = await Promise.all(
    applications.map((app) => getInterviewsForApplication(String(app.id)) as Promise<any[]>),
  ).then((lists) => lists.flat(), () => null);
  const now = Date.now();
  const upcomingInterviews = interviews && interviews
    .filter((i) => (i.status === 'SCHEDULED' || i.status === 'RESCHEDULED')
      && i.scheduledAt && new Date(i.scheduledAt).getTime() >= now)
    .sort((a, b) => String(a.scheduledAt).localeCompare(String(b.scheduledAt)));

  return { applications, upcomingInterviews, offers };
}
