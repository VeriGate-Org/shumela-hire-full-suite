package com.arthmatic.shumelahire.service.ai.features;

import com.arthmatic.shumelahire.dto.ai.SkillKeywordSuggestionDto.*;
import com.arthmatic.shumelahire.service.ai.AiCompletionResponse;
import com.arthmatic.shumelahire.service.ai.AiService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Register #45 (Half B) — a recruiter still hand-corrects sourcing keywords for Boolean search.
 * No deployment blocker: {@code ai.enabled}/provider=Bedrock is already the live production state
 * (confirmed 21 Dec via {@code deploy.yml}'s {@code cdk deploy} context flags), the same as every
 * other feature on this abstraction. Draft-and-accept: a recruiter reviews and edits the suggestion
 * before anything is saved, never an autonomous write.
 */
@Service
public class SkillKeywordSuggestionAiService {

    private static final Logger logger = LoggerFactory.getLogger(SkillKeywordSuggestionAiService.class);

    private final AiService aiService;
    private final ObjectMapper objectMapper;

    public SkillKeywordSuggestionAiService(AiService aiService, ObjectMapper objectMapper) {
        this.aiService = aiService;
        this.objectMapper = objectMapper;
    }

    public SkillKeywordSuggestionResult suggest(String userId, SkillKeywordSuggestionRequest request) {
        String systemPrompt = "You are a technical recruiter and sourcing specialist. Given a job posting's "
                + "title, description, and competencies, suggest sourcing-relevant skills and keywords. "
                + "Return JSON with these fields: "
                + "suggestedRequiredSkills (array of strings — core skills a candidate must have), "
                + "suggestedPreferredSkills (array of strings — skills that are a bonus, not essential), "
                + "sourcingKeywords (array of strings — Boolean-search-style terms for sourcing and CV "
                + "database search, including common synonyms and related technology/role names, e.g. "
                + "\"Java\" OR \"J2EE\" OR \"Spring Boot\" style clustering expressed as separate terms). "
                + "Return ONLY valid JSON, no markdown.";

        StringBuilder userPrompt = new StringBuilder();
        userPrompt.append("Job title: ").append(request.getTitle()).append("\n");
        if (request.getDescription() != null && !request.getDescription().isBlank()) {
            userPrompt.append("Description: ").append(request.getDescription()).append("\n");
        }
        if (request.getCompetencies() != null && !request.getCompetencies().isEmpty()) {
            userPrompt.append("Competencies: ").append(String.join(", ", request.getCompetencies())).append("\n");
        }

        AiCompletionResponse response = aiService.complete(userId, "SKILL_KEYWORD_SUGGESTION",
                systemPrompt, userPrompt.toString());

        try {
            return objectMapper.readValue(response.getContent(), SkillKeywordSuggestionResult.class);
        } catch (Exception e) {
            logger.error("Failed to parse skill/keyword suggestion AI response", e);
            SkillKeywordSuggestionResult result = new SkillKeywordSuggestionResult();
            result.setSuggestedRequiredSkills(List.of());
            result.setSuggestedPreferredSkills(List.of());
            result.setSourcingKeywords(List.of());
            return result;
        }
    }
}
