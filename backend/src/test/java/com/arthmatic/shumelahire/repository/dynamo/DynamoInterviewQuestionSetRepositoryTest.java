package com.arthmatic.shumelahire.repository.dynamo;

import com.arthmatic.shumelahire.entity.InterviewQuestion;
import com.arthmatic.shumelahire.entity.InterviewQuestionCategory;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Register #90 — the same serialize/deserialize round-trip
 * {@code DynamoInterviewQuestionSetRepository.toItem}/{@code toEntity} run against
 * {@code questionsJson}, exercised directly rather than against a live table (no DynamoDB
 * integration harness exists in this repo — see {@code DynamoRequisitionRepositoryTest}'s own
 * note on this).
 */
class DynamoInterviewQuestionSetRepositoryTest {

    private final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());

    @Test
    void questionsRoundTripThroughJsonWithStableIds() throws Exception {
        InterviewQuestion technical = new InterviewQuestion();
        technical.setText("Key risks in project finance and mitigants");
        technical.setCategory(InterviewQuestionCategory.TECHNICAL);
        technical.setEssential(true);

        InterviewQuestion behavioural = new InterviewQuestion();
        behavioural.setText("Tell us about a situation you've experienced in which you could not get everything done on time.");
        behavioural.setCategory(InterviewQuestionCategory.BEHAVIOURAL);
        behavioural.setCompetencyName("Planning and Organising");
        behavioural.setFollowUpPrompts(List.of("What were the reasons for this?", "How did you handle the situation?"));

        List<InterviewQuestion> original = List.of(technical, behavioural);
        String json = mapper.writeValueAsString(original);
        List<InterviewQuestion> roundTripped =
                mapper.readValue(json, new TypeReference<List<InterviewQuestion>>() {});

        assertEquals(2, roundTripped.size());
        assertEquals(InterviewQuestionCategory.TECHNICAL, roundTripped.get(0).getCategory());
        assertTrue(roundTripped.get(0).getEssential());
        // The id is assigned at construction (not derived from list position), so a question keeps
        // the same identity — and any InterviewQuestionScore referencing it stays valid — across a
        // round trip or a set re-save.
        assertEquals(technical.getId(), roundTripped.get(0).getId());
        assertEquals("Planning and Organising", roundTripped.get(1).getCompetencyName());
        assertEquals(2, roundTripped.get(1).getFollowUpPrompts().size());
    }
}
