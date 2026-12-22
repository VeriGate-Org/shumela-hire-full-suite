'use client';

import React, { useState } from 'react';
import { aiSkillKeywordSuggestionService } from '@/services/aiSkillKeywordSuggestionService';
import AiDisclaimer from './AiDisclaimer';
import { SkillKeywordSuggestionResult } from '@/types/ai';

interface AiSkillKeywordSuggestionProps {
  title: string;
  description: string;
  competencies?: string[];
  onApply?: (result: SkillKeywordSuggestionResult) => void;
}

export default function AiSkillKeywordSuggestion({ title, description, competencies, onApply }: AiSkillKeywordSuggestionProps) {
  const [result, setResult] = useState<SkillKeywordSuggestionResult | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const handleGenerate = async () => {
    setLoading(true);
    setError(null);
    try {
      const data = await aiSkillKeywordSuggestionService.suggest({
        title,
        description,
        competencies: competencies ?? [],
      });
      setResult(data);
    } catch (err) {
      console.error('Failed to suggest skills and keywords:', err);
      setError('Could not generate suggestions. Please try again.');
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="space-y-4">
      <button onClick={handleGenerate} disabled={loading || !title.trim()}
        className="px-4 py-2 text-sm bg-gold-500 text-violet-950 rounded-control hover:bg-gold-600 disabled:opacity-50 disabled:cursor-not-allowed">
        {loading ? 'Generating...' : 'Suggest Skills & Keywords'}
      </button>
      {!title.trim() && <p className="text-xs text-gray-500">Add a job title first.</p>}
      {error && <p className="text-sm text-red-600">{error}</p>}

      {result && (
        <div className="border border-gray-200 dark:border-gray-700 rounded-control p-4 space-y-4 bg-gray-50 dark:bg-charcoal">
          {result.suggestedRequiredSkills.length > 0 && (
            <div>
              <h5 className="text-xs font-semibold text-gray-600 uppercase tracking-wider mb-2">Suggested Required Skills</h5>
              <div className="flex flex-wrap gap-2">
                {result.suggestedRequiredSkills.map((skill, i) => (
                  <span key={i} className="px-2 py-1 bg-gold-50 text-violet-700 text-xs rounded-control">{skill}</span>
                ))}
              </div>
            </div>
          )}

          {result.suggestedPreferredSkills.length > 0 && (
            <div>
              <h5 className="text-xs font-semibold text-gray-600 uppercase tracking-wider mb-2">Suggested Preferred Skills</h5>
              <div className="flex flex-wrap gap-2">
                {result.suggestedPreferredSkills.map((skill, i) => (
                  <span key={i} className="px-2 py-1 bg-gold-50 text-violet-700 text-xs rounded-control">{skill}</span>
                ))}
              </div>
            </div>
          )}

          {result.sourcingKeywords.length > 0 && (
            <div>
              <h5 className="text-xs font-semibold text-gray-600 uppercase tracking-wider mb-2">Sourcing Keywords</h5>
              <div className="flex flex-wrap gap-2">
                {result.sourcingKeywords.map((kw, i) => (
                  <span key={i} className="px-2 py-1 bg-gray-100 text-gray-700 text-xs rounded-control">{kw}</span>
                ))}
              </div>
            </div>
          )}

          {result.suggestedRequiredSkills.length === 0 &&
            result.suggestedPreferredSkills.length === 0 &&
            result.sourcingKeywords.length === 0 && (
              <p className="text-sm text-gray-500">No suggestions came back. Try adding more detail to the description first.</p>
          )}

          {onApply && (
            <div className="flex gap-2 pt-2">
              <button onClick={() => onApply(result)}
                className="px-3 py-1.5 text-xs bg-gold-500 text-violet-950 rounded-control hover:bg-gold-600">
                Apply to Job Posting
              </button>
            </div>
          )}
          <AiDisclaimer level="advisory" />
        </div>
      )}
    </div>
  );
}
