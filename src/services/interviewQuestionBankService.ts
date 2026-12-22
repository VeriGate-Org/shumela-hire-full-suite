import { apiFetch } from '@/lib/api-fetch';
import { GeneratedQuestion } from '@/types/ai';

export type InterviewQuestionCategory = 'TECHNICAL' | 'BEHAVIOURAL' | 'MOTIVATIONAL';

export interface InterviewQuestion {
  id: string;
  text: string;
  category: InterviewQuestionCategory;
  competencyName?: string;
  essential: boolean;
  followUpPrompts: string[];
  displayOrder?: number;
}

export interface InterviewQuestionSet {
  id: string;
  title: string;
  requisitionId?: string;
  questions: InterviewQuestion[];
  isActive: boolean;
  createdBy?: string;
}

export const interviewQuestionBankService = {
  async getSet(setId: string): Promise<InterviewQuestionSet | null> {
    const response = await apiFetch(`/api/interview-question-sets/${setId}`);
    if (!response.ok) return null;
    return await response.json();
  },

  async getGenericSets(): Promise<InterviewQuestionSet[]> {
    const response = await apiFetch('/api/interview-question-sets/generic');
    if (!response.ok) return [];
    return await response.json();
  },

  async getSetsForRequisition(requisitionId: string): Promise<InterviewQuestionSet[]> {
    const response = await apiFetch(`/api/interview-question-sets/requisition/${requisitionId}`);
    if (!response.ok) return [];
    return await response.json();
  },

  async createSet(title: string, createdBy: string, requisitionId?: string): Promise<InterviewQuestionSet | null> {
    const params = new URLSearchParams({ title, createdBy });
    if (requisitionId) params.set('requisitionId', requisitionId);
    const response = await apiFetch(`/api/interview-question-sets?${params.toString()}`, { method: 'POST' });
    if (!response.ok) return null;
    return await response.json();
  },

  async importFromAi(setId: string, questions: GeneratedQuestion[]): Promise<boolean> {
    const response = await apiFetch(`/api/interview-question-sets/${setId}/import-ai-suggestions`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(questions),
    });
    return response.ok;
  },

  async addQuestion(
    setId: string,
    question: {
      text: string;
      category: InterviewQuestionCategory;
      competencyName?: string | null;
      essential: boolean;
    },
  ): Promise<InterviewQuestionSet | null> {
    const response = await apiFetch(`/api/interview-question-sets/${setId}/questions`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(question),
    });
    if (!response.ok) return null;
    return await response.json();
  },

  async removeQuestion(setId: string, questionId: string): Promise<InterviewQuestionSet | null> {
    const response = await apiFetch(`/api/interview-question-sets/${setId}/questions/${questionId}`, {
      method: 'DELETE',
    });
    if (!response.ok) return null;
    return await response.json();
  },
};
