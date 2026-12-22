package com.arthmatic.shumelahire.dto.ai;

import java.util.List;

public class SkillKeywordSuggestionDto {

    public static class SkillKeywordSuggestionRequest {
        private String title;
        private String description;
        private List<String> competencies;

        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public String getDescription() { return description; }
        public void setDescription(String description) { this.description = description; }
        public List<String> getCompetencies() { return competencies; }
        public void setCompetencies(List<String> competencies) { this.competencies = competencies; }
    }

    public static class SkillKeywordSuggestionResult {
        private List<String> suggestedRequiredSkills;
        private List<String> suggestedPreferredSkills;
        /** Boolean-search terms with synonym clustering ("Java" OR "J2EE" OR "Spring Boot") — a
         *  different shape from a flat required-skill list, so it is not merged into either. */
        private List<String> sourcingKeywords;

        public List<String> getSuggestedRequiredSkills() { return suggestedRequiredSkills; }
        public void setSuggestedRequiredSkills(List<String> suggestedRequiredSkills) { this.suggestedRequiredSkills = suggestedRequiredSkills; }
        public List<String> getSuggestedPreferredSkills() { return suggestedPreferredSkills; }
        public void setSuggestedPreferredSkills(List<String> suggestedPreferredSkills) { this.suggestedPreferredSkills = suggestedPreferredSkills; }
        public List<String> getSourcingKeywords() { return sourcingKeywords; }
        public void setSourcingKeywords(List<String> sourcingKeywords) { this.sourcingKeywords = sourcingKeywords; }
    }
}
