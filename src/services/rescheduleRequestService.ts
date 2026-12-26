import { apiFetch } from '@/lib/api-fetch';

export type RescheduleRequestStatus = 'PENDING' | 'ACCEPTED' | 'DECLINED' | 'WITHDRAWN';

export interface RescheduleRequest {
  id: string;
  interviewId: string;
  requestedBy: string;
  reason: string;
  proposedAt?: string | null;
  status: RescheduleRequestStatus;
  decisionNote?: string | null;
  actionedBy?: string | null;
  actionedAt?: string | null;
  createdAt?: string | null;
}

/** Register #118 — interviewers ask for an interview to be moved; coordinators decide. */
export const rescheduleRequestService = {
  async forInterview(interviewId: string): Promise<RescheduleRequest[]> {
    const response = await apiFetch(`/api/interviews/${interviewId}/reschedule-requests`);
    if (!response.ok) return [];
    return response.json();
  },

  async pending(): Promise<RescheduleRequest[]> {
    const response = await apiFetch('/api/reschedule-requests');
    if (!response.ok) return [];
    return response.json();
  },

  async request(interviewId: string, reason: string, proposedAt?: string): Promise<RescheduleRequest | null> {
    const params = new URLSearchParams({ reason });
    if (proposedAt) params.set('proposedAt', proposedAt);
    const response = await apiFetch(
      `/api/interviews/${interviewId}/reschedule-requests?${params.toString()}`, { method: 'POST' });
    if (!response.ok) return null;
    return response.json();
  },

  async accept(requestId: string, newScheduledAt: string): Promise<boolean> {
    const response = await apiFetch(
      `/api/reschedule-requests/${requestId}/accept?newScheduledAt=${encodeURIComponent(newScheduledAt)}`,
      { method: 'POST' });
    return response.ok;
  },

  async decline(requestId: string, decisionNote: string): Promise<boolean> {
    const response = await apiFetch(
      `/api/reschedule-requests/${requestId}/decline?decisionNote=${encodeURIComponent(decisionNote)}`,
      { method: 'POST' });
    return response.ok;
  },

  async withdraw(requestId: string): Promise<boolean> {
    const response = await apiFetch(`/api/reschedule-requests/${requestId}/withdraw`, { method: 'POST' });
    return response.ok;
  },
};
