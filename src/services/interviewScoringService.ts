import { apiFetch } from '@/lib/api-fetch';
import { InterviewQuestionCategory } from '@/services/interviewQuestionBankService';

export interface InterviewQuestionScore {
  id: string;
  interviewId: string;
  questionId: string;
  questionTextSnapshot: string;
  category: InterviewQuestionCategory;
  panelistUserId: string;
  score: number;
  note?: string;
  submittedAt?: string;
}

export interface QuestionScoreInput {
  questionId: string;
  score: number;
  note?: string;
}

export interface SectionAverage {
  average: number;
  scoredCount: number;
  confidenceNote: string;
}

export const interviewScoringService = {
  async getScores(interviewId: string): Promise<InterviewQuestionScore[]> {
    const response = await apiFetch(`/api/interviews/${interviewId}/question-scores`);
    if (!response.ok) return [];
    return await response.json();
  },

  async getSectionAverages(interviewId: string): Promise<Partial<Record<InterviewQuestionCategory, SectionAverage>>> {
    const response = await apiFetch(`/api/interviews/${interviewId}/question-scores/averages`);
    if (!response.ok) return {};
    return await response.json();
  },

  async submitScores(interviewId: string, panelistUserId: string, scores: QuestionScoreInput[]): Promise<boolean> {
    const response = await apiFetch(
      `/api/interviews/${interviewId}/question-scores?panelistUserId=${encodeURIComponent(panelistUserId)}`,
      {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(scores),
      },
    );
    return response.ok;
  },

  async assignQuestionSet(interviewId: string, questionSetId: string): Promise<boolean> {
    const response = await apiFetch(
      `/api/interviews/${interviewId}/question-set?questionSetId=${encodeURIComponent(questionSetId)}`,
      { method: 'POST' },
    );
    return response.ok;
  },
};
