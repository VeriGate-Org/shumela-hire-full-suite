package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.Interview;
import com.arthmatic.shumelahire.entity.InterviewFeedback;
import com.arthmatic.shumelahire.entity.InterviewStatus;
import com.arthmatic.shumelahire.entity.InterviewType;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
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

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * Register #90: {@code generateInterviewsCSV}'s Technical/Communication/Cultural Score columns
 * read {@code Interview.technicalScore}/{@code communicationScore}/{@code culturalFitScore} —
 * fields never populated by any live code path, so these three columns were permanently blank for
 * every interview this export has ever generated. Pins the fix: averaged from the real, populated
 * per-panelist {@code InterviewFeedback} rows instead.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ReportingServiceInterviewCsvTest {

    @Mock private ApplicationDataRepository applicationRepository;
    @Mock private InterviewDataRepository interviewRepository;
    @Mock private InterviewFeedbackDataRepository interviewFeedbackRepository;
    @Mock private ApplicantDataRepository applicantRepository;
    @Mock private PerformanceAnalyticsService performanceAnalyticsService;

    @InjectMocks
    private ReportingService service;

    @Test
    @DisplayName("the score columns are averaged from real InterviewFeedback rows, not permanently blank")
    void scoreColumnsUseRealFeedbackData() {
        Applicant applicant = new Applicant();
        applicant.setName("Thandi");
        applicant.setSurname("Molefe");
        Application application = new Application();
        application.setApplicant(applicant);
        application.setJobTitle("Communications Specialist");

        Interview interview = new Interview();
        interview.setId("interview-1");
        interview.setApplication(application);
        interview.setType(InterviewType.VIDEO);
        interview.setStatus(InterviewStatus.COMPLETED);
        interview.setScheduledAt(LocalDateTime.of(2026, 1, 1, 9, 0));
        interview.setInterviewerName("Panel Chair");

        InterviewFeedback feedback = new InterviewFeedback();
        feedback.setTechnicalSkills(4);
        feedback.setCommunicationSkills(5);
        feedback.setCulturalFit(3);

        when(interviewRepository.findByScheduledAtBetween(any(), any())).thenReturn(List.of(interview));
        when(interviewFeedbackRepository.findByInterviewIdOrderBySubmittedAtDesc("interview-1"))
                .thenReturn(List.of(feedback));

        String csv = service.generateInterviewsCSV(
                LocalDateTime.of(2026, 1, 1, 0, 0), LocalDateTime.of(2026, 1, 2, 0, 0));

        String[] lines = csv.split("\n");
        assertThat(lines).hasSize(2);
        assertThat(lines[1]).contains("\"4.0\"", "\"5.0\"", "\"3.0\"");
    }
}
