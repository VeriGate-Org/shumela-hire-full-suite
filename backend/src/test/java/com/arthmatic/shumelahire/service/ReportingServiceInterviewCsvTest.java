package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.Interview;
import com.arthmatic.shumelahire.entity.InterviewFeedback;
import com.arthmatic.shumelahire.entity.InterviewQuestionCategory;
import com.arthmatic.shumelahire.entity.InterviewStatus;
import com.arthmatic.shumelahire.entity.InterviewType;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.InterviewDataRepository;
import com.arthmatic.shumelahire.repository.InterviewFeedbackDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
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
import java.util.Map;
import java.util.Optional;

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
    @Mock private UserDataRepository userRepository;
    @Mock private InterviewScoringService interviewScoringService;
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
        when(applicationRepository.findById("app-interview-1")).thenReturn(Optional.of(application));

        Interview interview = new Interview();
        interview.setId("interview-1");
        interview.setApplicationId("app-interview-1");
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

    /**
     * Register #112: a real interview's {@code application} is never populated by
     * {@code DynamoInterviewRepository.toEntity} — only {@code applicationId} is — so this fixture
     * goes through {@code applicationRepository.findById} like the real repository path does,
     * rather than calling {@code interview.setApplication(...)} directly, which hid the NPE every
     * test here passed straight over.
     */
    private Interview interviewWithApplicant(String interviewId, String applicantFirst) {
        Applicant applicant = new Applicant();
        applicant.setName(applicantFirst);
        applicant.setSurname("Molefe");
        Application application = new Application();
        application.setApplicant(applicant);
        application.setJobTitle("Communications Specialist");
        String applicationId = "app-" + interviewId;
        when(applicationRepository.findById(applicationId)).thenReturn(Optional.of(application));

        Interview interview = new Interview();
        interview.setId(interviewId);
        interview.setApplicationId(applicationId);
        interview.setType(InterviewType.VIDEO);
        interview.setStatus(InterviewStatus.COMPLETED);
        interview.setScheduledAt(LocalDateTime.of(2026, 1, 1, 9, 0));
        return interview;
    }

    @Test
    @DisplayName("register #103: the Interviewer column is resolved from the real interviewerId, not the dead denormalised field")
    void interviewerColumnResolvesRealUser() {
        Interview interview = interviewWithApplicant("interview-2", "Thandi");
        interview.setInterviewerId("user-1");

        User interviewer = new User();
        interviewer.setFirstName("Nomvula");
        interviewer.setLastName("Dlamini");

        when(interviewRepository.findByScheduledAtBetween(any(), any())).thenReturn(List.of(interview));
        when(userRepository.findById("user-1")).thenReturn(Optional.of(interviewer));
        when(interviewFeedbackRepository.findByInterviewIdOrderBySubmittedAtDesc("interview-2")).thenReturn(List.of());
        when(interviewScoringService.computeSectionAverages("interview-2")).thenReturn(Map.of());

        String csv = service.generateInterviewsCSV(
                LocalDateTime.of(2026, 1, 1, 0, 0), LocalDateTime.of(2026, 1, 2, 0, 0));

        assertThat(csv).contains("Nomvula Dlamini");
    }

    @Test
    @DisplayName("register #103: interviewer lookups are batched — one findById per distinct id, not one per interview")
    void interviewerLookupIsBatchedAcrossInterviews() {
        Interview first = interviewWithApplicant("interview-3", "Thandi");
        first.setInterviewerId("user-1");
        Interview second = interviewWithApplicant("interview-4", "Sipho");
        second.setInterviewerId("user-1");

        User interviewer = new User();
        interviewer.setFirstName("Nomvula");
        interviewer.setLastName("Dlamini");

        when(interviewRepository.findByScheduledAtBetween(any(), any())).thenReturn(List.of(first, second));
        when(userRepository.findById("user-1")).thenReturn(Optional.of(interviewer));
        when(interviewFeedbackRepository.findByInterviewIdOrderBySubmittedAtDesc(any())).thenReturn(List.of());
        when(interviewScoringService.computeSectionAverages(any())).thenReturn(Map.of());

        service.generateInterviewsCSV(LocalDateTime.of(2026, 1, 1, 0, 0), LocalDateTime.of(2026, 1, 2, 0, 0));

        org.mockito.Mockito.verify(userRepository, org.mockito.Mockito.times(1)).findById("user-1");
    }

    @Test
    @DisplayName("register #103: the structured per-question category scores (register #90) appear as their own columns")
    void structuredScoresAppearAsOwnColumns() {
        Interview interview = interviewWithApplicant("interview-5", "Thandi");

        when(interviewRepository.findByScheduledAtBetween(any(), any())).thenReturn(List.of(interview));
        when(interviewFeedbackRepository.findByInterviewIdOrderBySubmittedAtDesc("interview-5")).thenReturn(List.of());
        when(interviewScoringService.computeSectionAverages("interview-5")).thenReturn(Map.of(
                InterviewQuestionCategory.TECHNICAL, new InterviewScoringService.SectionAverage(4.0, 2, "averaged across 2 score(s)"),
                InterviewQuestionCategory.BEHAVIOURAL, new InterviewScoringService.SectionAverage(3.5, 2, "averaged across 2 score(s)"),
                InterviewQuestionCategory.MOTIVATIONAL, new InterviewScoringService.SectionAverage(4.5, 2, "averaged across 2 score(s)")
        ));

        String csv = service.generateInterviewsCSV(
                LocalDateTime.of(2026, 1, 1, 0, 0), LocalDateTime.of(2026, 1, 2, 0, 0));

        String header = csv.split("\n")[0];
        assertThat(header).contains("Structured Technical", "Structured Behavioural", "Structured Motivational");
        String row = csv.split("\n")[1];
        assertThat(row).contains("\"4.0\"", "\"3.5\"", "\"4.5\"");
    }

    @Test
    @DisplayName("register #103: the PDF export contains the same real data as the CSV")
    void pdfExportContainsRealData() throws Exception {
        Interview interview = interviewWithApplicant("interview-6", "Thandi");
        interview.setInterviewerId("user-1");

        User interviewer = new User();
        interviewer.setFirstName("Nomvula");
        interviewer.setLastName("Dlamini");

        when(interviewRepository.findByScheduledAtBetween(any(), any())).thenReturn(List.of(interview));
        when(userRepository.findById("user-1")).thenReturn(Optional.of(interviewer));
        when(interviewFeedbackRepository.findByInterviewIdOrderBySubmittedAtDesc("interview-6")).thenReturn(List.of());
        when(interviewScoringService.computeSectionAverages("interview-6")).thenReturn(Map.of());

        byte[] pdf = service.generateInterviewsPdf(
                LocalDateTime.of(2026, 1, 1, 0, 0), LocalDateTime.of(2026, 1, 2, 0, 0));

        assertThat(pdf).isNotEmpty();
        try (PDDocument document = Loader.loadPDF(pdf)) {
            String text = new PDFTextStripper().getText(document);
            // "Communications Specialist" doesn't fit the Job Title column's fixed width and is
            // correctly truncated with an ellipsis rather than overflowing into the next column.
            assertThat(text).contains("Thandi", "Nomvula Dlamini", "Communications Speci");
        }
    }

    @Test
    @DisplayName("register #103: an empty result set still produces a valid one-page PDF, not a crash")
    void pdfExportHandlesNoInterviews() throws Exception {
        when(interviewRepository.findByScheduledAtBetween(any(), any())).thenReturn(List.of());

        byte[] pdf = service.generateInterviewsPdf(
                LocalDateTime.of(2026, 1, 1, 0, 0), LocalDateTime.of(2026, 1, 2, 0, 0));

        assertThat(pdf).isNotEmpty();
        try (PDDocument document = Loader.loadPDF(pdf)) {
            assertThat(document.getNumberOfPages()).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("register #104: the single-interview PDF carries that interview's own real data, with a candidate-focused subtitle, not a date range")
    void singleInterviewPdfContainsRealData() throws Exception {
        Interview interview = interviewWithApplicant("interview-7", "Thandi");
        interview.setInterviewerId("user-1");

        User interviewer = new User();
        interviewer.setFirstName("Nomvula");
        interviewer.setLastName("Dlamini");

        when(interviewRepository.findById("interview-7")).thenReturn(Optional.of(interview));
        when(userRepository.findById("user-1")).thenReturn(Optional.of(interviewer));
        when(interviewFeedbackRepository.findByInterviewIdOrderBySubmittedAtDesc("interview-7")).thenReturn(List.of());
        when(interviewScoringService.computeSectionAverages("interview-7")).thenReturn(Map.of());

        byte[] pdf = service.generateSingleInterviewReportPdf("interview-7");

        assertThat(pdf).isNotEmpty();
        try (PDDocument document = Loader.loadPDF(pdf)) {
            assertThat(document.getNumberOfPages()).isEqualTo(1);
            String text = new PDFTextStripper().getText(document);
            assertThat(text).contains("Thandi Molefe", "Nomvula Dlamini", "Communications Speci");
            assertThat(text).doesNotContain("Scheduled ");
        }
    }

    @Test
    @DisplayName("register #104: an unknown interview id is a real not-found, not a crash")
    void singleInterviewPdfRejectsUnknownId() {
        when(interviewRepository.findById("missing")).thenReturn(Optional.empty());

        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> service.generateSingleInterviewReportPdf("missing"));
    }

    @Test
    @DisplayName("register #112: the custom-report builder's interviews report survives an unhydrated application too — the same gap, a different call site")
    void customInterviewsReportSurvivesUnhydratedApplication() {
        Interview interview = interviewWithApplicant("interview-8", "Thandi");

        when(interviewRepository.findByScheduledAtBetween(any(), any())).thenReturn(List.of(interview));

        Map<String, Object> reportConfig = Map.of(
                "reportType", "interviews",
                "startDate", "2026-01-01T00:00:00",
                "endDate", "2026-01-02T00:00:00",
                "fields", List.of("id", "applicant_name", "job_title"),
                "filters", Map.of());

        String csv = service.generateCustomReport(reportConfig);

        assertThat(csv).contains("Thandi Molefe", "Communications Specialist");
    }
}
