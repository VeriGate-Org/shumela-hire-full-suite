package com.arthmatic.shumelahire.entity;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The panel the screen draws has to reach the screen.
 *
 * <p>{@code expectedPanelistUserIds} was {@code @JsonIgnore} while only {@code requiresFeedback()}
 * read it, server-side. The Chase write-ups confirmation later built its "Chasing: …" line on that
 * same field, read from the interview JSON — where it was never present. The expression
 * {@code (interview.expectedPanelistUserIds ?? [])} therefore produced an empty list every time,
 * and every row in that dialog reported "No panelist found for this interview" however full the
 * panel was, while the button beneath still offered to chase them.
 *
 * <p>Nothing failed: the server recomputes the panel when the chase is actually sent, so the
 * notifications went to the right people and only the preview lied. A backend field quietly
 * dropping out of a payload is invisible to every test that exercises either side alone, which is
 * why this one asserts the wire format directly.
 */
class InterviewPanelSerialisationTest {

    private final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());

    private Interview hydratedInterview() {
        Interview interview = new Interview();
        interview.setId("interview-1");
        interview.setScheduledAt(LocalDateTime.now());
        interview.setInterviewerId("primary-1");
        interview.setExpectedPanelistUserIds(List.of("primary-1", "panelist-2"));
        return interview;
    }

    @Test
    @DisplayName("The expected panel is published, so the chase dialog can name who is being asked")
    void expectedPanelReachesTheClient() throws Exception {
        JsonNode json = mapper.readTree(mapper.writeValueAsString(hydratedInterview()));

        assertTrue(json.has("expectedPanelistUserIds"),
                "the chase dialog reads this field off the interview payload; without it every row "
                        + "claims the interview has no panelists");
        assertEquals(2, json.get("expectedPanelistUserIds").size());
        assertEquals("primary-1", json.get("expectedPanelistUserIds").get(0).asText());
    }

    @Test
    @DisplayName("An un-hydrated interview publishes an empty panel, not a missing field")
    void unhydratedPublishesEmptyRatherThanAbsent() throws Exception {
        Interview bare = new Interview();
        bare.setId("interview-2");
        bare.setScheduledAt(LocalDateTime.now());

        JsonNode json = mapper.readTree(mapper.writeValueAsString(bare));

        // The client distinguishes "no panel on this interview" from "everyone already filed", and
        // can only do that if the empty case still arrives as a list.
        assertTrue(json.has("expectedPanelistUserIds"));
        assertEquals(0, json.get("expectedPanelistUserIds").size());
    }

    @Test
    @DisplayName("Filed feedback is published alongside it, so the two can be compared client-side")
    void feedbacksArePublishedToo() throws Exception {
        Interview interview = hydratedInterview();
        InterviewFeedback filed = new InterviewFeedback();
        filed.setSubmittedBy("panelist-2");
        filed.setInterviewerName("A Panelist");
        interview.setFeedbacks(List.of(filed));

        JsonNode json = mapper.readTree(mapper.writeValueAsString(interview));

        assertEquals(1, json.get("feedbacks").size());
        assertEquals("panelist-2", json.get("feedbacks").get(0).get("submittedBy").asText());
    }
}
