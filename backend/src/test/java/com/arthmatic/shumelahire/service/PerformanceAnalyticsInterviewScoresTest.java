package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Interview;
import com.arthmatic.shumelahire.entity.InterviewFeedback;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.InterviewDataRepository;
import com.arthmatic.shumelahire.repository.InterviewFeedbackDataRepository;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * Register #90: {@code Interview.technicalScore}/{@code communicationScore}/
 * {@code culturalFitScore} are never populated by any live code path — {@code submitFeedback} only
 * ever sets these on the per-panelist {@code InterviewFeedback} row, not on {@code Interview}
 * itself. {@code getInterviewPerformanceAnalytics()}'s interviewer-effectiveness and feedback-trend
 * stats silently averaged this always-empty data to 0.0 for every interviewer, indistinguishable
 * from a real zero score. This pins the fix: averaged from the real, populated
 * {@code InterviewFeedback} rows instead, {@code null} (not 0) when nobody has scored a field yet.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PerformanceAnalyticsInterviewScoresTest {

    @Mock private ApplicationDataRepository applicationRepository;
    @Mock private InterviewDataRepository interviewRepository;
    @Mock private InterviewFeedbackDataRepository interviewFeedbackRepository;

    @InjectMocks
    private PerformanceAnalyticsService service;

    @Test
    @DisplayName("interviewer effectiveness averages real InterviewFeedback scores, not the always-null Interview fields")
    void interviewerEffectivenessUsesRealFeedbackData() {
        Interview interview = new Interview();
        interview.setId("interview-1");
        interview.setInterviewerName("Thandi Molefe");

        InterviewFeedback feedbackA = new InterviewFeedback();
        feedbackA.setTechnicalSkills(4);
        feedbackA.setCommunicationSkills(5);
        feedbackA.setCulturalFit(3);
        InterviewFeedback feedbackB = new InterviewFeedback();
        feedbackB.setTechnicalSkills(2);
        feedbackB.setCommunicationSkills(null); // one panelist skipped this field
        feedbackB.setCulturalFit(5);

        when(interviewRepository.findAll()).thenReturn(List.of(interview));
        when(interviewFeedbackRepository.findByInterviewIdOrderBySubmittedAtDesc("interview-1"))
                .thenReturn(List.of(feedbackA, feedbackB));

        Map<String, Object> analytics = service.getInterviewPerformanceAnalytics();

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> interviewerStats = (List<Map<String, Object>>) analytics.get("interviewerStats");
        Map<String, Object> stat = interviewerStats.get(0);

        assertThat(stat.get("averageTechnicalScore")).isEqualTo(3.0); // (4+2)/2
        assertThat(stat.get("averageCommunicationScore")).isEqualTo(5.0); // only feedbackA answered it
        assertThat(stat.get("averageCulturalScore")).isEqualTo(4.0); // (3+5)/2
    }

    @Test
    @DisplayName("feedback trends report null, not a fabricated 0.0, when no interview has any feedback yet")
    void feedbackTrendsReportNullWhenNoDataExists() {
        Interview interview = new Interview();
        interview.setId("interview-2");

        when(interviewRepository.findAll()).thenReturn(List.of(interview));
        when(interviewFeedbackRepository.findByInterviewIdOrderBySubmittedAtDesc("interview-2"))
                .thenReturn(List.of());

        Map<String, Object> analytics = service.getInterviewPerformanceAnalytics();

        @SuppressWarnings("unchecked")
        Map<String, Object> trends = (Map<String, Object>) analytics.get("feedbackTrends");
        assertThat(trends.get("averageTechnicalScore")).isNull();
        assertThat(trends.get("averageCommunicationScore")).isNull();
        assertThat(trends.get("averageCulturalScore")).isNull();
    }
}
