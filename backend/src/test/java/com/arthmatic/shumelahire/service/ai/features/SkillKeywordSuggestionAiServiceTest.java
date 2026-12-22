package com.arthmatic.shumelahire.service.ai.features;

import com.arthmatic.shumelahire.dto.ai.SkillKeywordSuggestionDto.SkillKeywordSuggestionRequest;
import com.arthmatic.shumelahire.dto.ai.SkillKeywordSuggestionDto.SkillKeywordSuggestionResult;
import com.arthmatic.shumelahire.service.ai.AiCompletionResponse;
import com.arthmatic.shumelahire.service.ai.AiService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Register #45 (Half B). */
@ExtendWith(MockitoExtension.class)
class SkillKeywordSuggestionAiServiceTest {

    @Mock
    private AiService aiService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private SkillKeywordSuggestionAiService service;

    @Test
    @DisplayName("parses a well-formed AI response into the three suggestion lists")
    void parsesWellFormedResponse() {
        service = new SkillKeywordSuggestionAiService(aiService, objectMapper);
        String json = "{\"suggestedRequiredSkills\":[\"Java\",\"Spring Boot\"],"
                + "\"suggestedPreferredSkills\":[\"Kubernetes\"],"
                + "\"sourcingKeywords\":[\"Java\",\"J2EE\",\"Spring Boot\"]}";
        when(aiService.complete(anyString(), eq("SKILL_KEYWORD_SUGGESTION"), anyString(), anyString()))
                .thenReturn(new AiCompletionResponse(json, "model", 10, 10, "bedrock"));

        SkillKeywordSuggestionRequest request = new SkillKeywordSuggestionRequest();
        request.setTitle("Senior Backend Engineer");
        request.setDescription("Build and operate microservices.");
        request.setCompetencies(List.of("Problem solving"));

        SkillKeywordSuggestionResult result = service.suggest("user-1", request);

        assertEquals(List.of("Java", "Spring Boot"), result.getSuggestedRequiredSkills());
        assertEquals(List.of("Kubernetes"), result.getSuggestedPreferredSkills());
        assertEquals(List.of("Java", "J2EE", "Spring Boot"), result.getSourcingKeywords());
    }

    @Test
    @DisplayName("a malformed AI response degrades to empty lists rather than throwing")
    void malformedResponseDegradesGracefully() {
        service = new SkillKeywordSuggestionAiService(aiService, objectMapper);
        when(aiService.complete(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new AiCompletionResponse("not json", "model", 10, 10, "bedrock"));

        SkillKeywordSuggestionRequest request = new SkillKeywordSuggestionRequest();
        request.setTitle("Senior Backend Engineer");

        SkillKeywordSuggestionResult result = service.suggest("user-1", request);

        assertTrue(result.getSuggestedRequiredSkills().isEmpty());
        assertTrue(result.getSuggestedPreferredSkills().isEmpty());
        assertTrue(result.getSourcingKeywords().isEmpty());
    }

    @Test
    @DisplayName("the user prompt names the job title, description, and competencies")
    void promptIncludesJobContext() {
        service = new SkillKeywordSuggestionAiService(aiService, objectMapper);
        when(aiService.complete(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new AiCompletionResponse(
                        "{\"suggestedRequiredSkills\":[],\"suggestedPreferredSkills\":[],\"sourcingKeywords\":[]}",
                        "model", 10, 10, "bedrock"));

        SkillKeywordSuggestionRequest request = new SkillKeywordSuggestionRequest();
        request.setTitle("Senior Backend Engineer");
        request.setDescription("Build and operate microservices.");
        request.setCompetencies(List.of("Problem solving", "Ownership"));

        service.suggest("user-1", request);

        org.mockito.ArgumentCaptor<String> promptCaptor = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(aiService).complete(eq("user-1"), eq("SKILL_KEYWORD_SUGGESTION"), anyString(), promptCaptor.capture());

        String prompt = promptCaptor.getValue();
        assertTrue(prompt.contains("Senior Backend Engineer"));
        assertTrue(prompt.contains("Build and operate microservices."));
        assertTrue(prompt.contains("Problem solving"));
        assertTrue(prompt.contains("Ownership"));
    }
}
