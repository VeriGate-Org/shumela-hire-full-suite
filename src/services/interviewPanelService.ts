import { apiFetch } from '@/lib/api-fetch';

export type InterviewPanelRole = 'CHAIR' | 'MEMBER';

export interface InterviewPanelMember {
  id: string;
  userId: string;
  role: InterviewPanelRole;
  invitedAt?: string;
  confirmedAt?: string;
  name?: string;
  email?: string;
}

export const interviewPanelService = {
  async getPanel(interviewId: string): Promise<InterviewPanelMember[]> {
    const response = await apiFetch(`/api/interviews/${interviewId}/panel`);
    if (!response.ok) return [];
    return await response.json();
  },

  async assignPanelMember(
    interviewId: string,
    userId: string,
    role: InterviewPanelRole = 'MEMBER',
  ): Promise<boolean> {
    const response = await apiFetch(
      `/api/interviews/${interviewId}/panel?userId=${encodeURIComponent(userId)}&role=${role}`,
      { method: 'POST' },
    );
    return response.ok;
  },

  async removePanelMember(interviewId: string, userId: string): Promise<boolean> {
    const response = await apiFetch(
      `/api/interviews/${interviewId}/panel/${encodeURIComponent(userId)}`,
      { method: 'DELETE' },
    );
    return response.ok;
  },
};
