import { apiFetch, refusalMessage } from '@/lib/api-fetch';

export type ReferenceCheckStatus = 'PENDING_SEND' | 'SENT' | 'COMPLETED' | 'EXPIRED';

export type ReferenceCheckCompletionMethod = 'SELF_SERVICE' | 'PHONE';

export interface ReferenceCheckResponse {
  questionId: string;
  questionText: string;
  answerText?: string;
}

export interface ReferenceCheck {
  id: string;
  refereeName: string;
  refereeEmail: string;
  refereePhone?: string;
  relationshipToApplicant?: string;
  status: ReferenceCheckStatus;
  completionMethod?: ReferenceCheckCompletionMethod;
  completedByUserId?: string;
  requestedBy?: string;
  requestedAt?: string;
  sentAt?: string;
  completedAt?: string;
  lastReminderSentAt?: string;
  responses?: ReferenceCheckResponse[];
}

export interface RequestReferenceCheckInput {
  refereeName: string;
  refereeEmail: string;
  refereePhone?: string;
  relationshipToApplicant?: string;
}

export const referenceCheckService = {
  // ── Staff-facing (authenticated) ──────────────────────────────────────────

  async requestReferenceCheck(applicationId: string, body: RequestReferenceCheckInput): Promise<ReferenceCheck> {
    const response = await apiFetch(`/api/applications/${applicationId}/reference-checks`, {
      method: 'POST',
      body: JSON.stringify(body),
    });
    if (!response.ok) throw new Error(await refusalMessage(response));
    return response.json();
  },

  async getReferenceChecksForApplication(applicationId: string): Promise<ReferenceCheck[]> {
    const response = await apiFetch(`/api/applications/${applicationId}/reference-checks`);
    if (!response.ok) throw new Error(await refusalMessage(response));
    return response.json();
  },

  /** The phone-fallback path — staff fill in the same question set live during a call. */
  async completeByPhone(id: string, answers: string[]): Promise<ReferenceCheck> {
    const response = await apiFetch(`/api/reference-checks/${id}/phone-completion`, {
      method: 'PATCH',
      body: JSON.stringify({ answers }),
    });
    if (!response.ok) throw new Error(await refusalMessage(response));
    return response.json();
  },

  async needsFollowUp(reminderWindowDays = 5): Promise<ReferenceCheck[]> {
    const response = await apiFetch(`/api/reference-checks/needs-follow-up?reminderWindowDays=${reminderWindowDays}`);
    if (!response.ok) throw new Error(await refusalMessage(response));
    return response.json();
  },

  /** The current question template — needed by the staff phone-completion screen, since a
   *  not-yet-completed ReferenceCheck has no `responses` to read question text from yet. */
  async getCurrentQuestions(): Promise<string[]> {
    const response = await apiFetch('/api/reference-checks/template/questions');
    if (!response.ok) throw new Error(await refusalMessage(response));
    return response.json();
  },

  /** Replaces the tenant's question set. ADMIN/HR_MANAGER only — narrower than the read above. */
  async updateQuestions(questions: string[]): Promise<string[]> {
    const response = await apiFetch('/api/reference-checks/template/questions', {
      method: 'PUT',
      body: JSON.stringify({ questions }),
    });
    if (!response.ok) throw new Error(await refusalMessage(response));
    const body = await response.json();
    return body.questions;
  },

  // ── Referee-facing (unauthenticated, token-scoped) ────────────────────────
  // apiFetch degrades gracefully with no session — these calls carry no auth token and hit the
  // backend's blanket /api/public/** permit-all rule, same as the careers page.

  async getByToken(token: string): Promise<{
    candidateName: string;
    jobTitle: string;
    refereeName: string;
    questions: string[];
  } | null> {
    const response = await apiFetch(`/api/public/reference-checks/${token}`);
    if (response.status === 404) return null;
    if (!response.ok) throw new Error(await refusalMessage(response));
    return response.json();
  },

  /** Returns false (not a thrown error) for an already-consumed/expired/unknown token — the
   *  backend deliberately gives no detail beyond "not found" for any of those three cases. */
  async submitByToken(token: string, answers: string[]): Promise<boolean> {
    const response = await apiFetch(`/api/public/reference-checks/${token}/submit`, {
      method: 'POST',
      body: JSON.stringify({ answers }),
    });
    if (response.status === 404) return false;
    if (!response.ok) throw new Error(await refusalMessage(response));
    return true;
  },
};
