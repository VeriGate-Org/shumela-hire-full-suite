import { tryApi } from '@/services/aiService';
import { SkillKeywordSuggestionRequest, SkillKeywordSuggestionResult } from '@/types/ai';

export const aiSkillKeywordSuggestionService = {
  async suggest(request: SkillKeywordSuggestionRequest): Promise<SkillKeywordSuggestionResult> {
    const data = await tryApi<SkillKeywordSuggestionResult>('/api/ai/skill-keyword-suggestion/generate', {
      method: 'POST',
      body: JSON.stringify(request),
    });
    if (!data) throw new Error('AI service unavailable');
    return data;
  },
};
