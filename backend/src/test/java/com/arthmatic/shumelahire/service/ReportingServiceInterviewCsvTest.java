package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.Interview;
import com.arthmatic.shumelahire.entity.InterviewFeedback;
import com.arthmatic.shumelahire.entity.InterviewQuestionCategory;
import com.arthmatic.shumelahire.entity.InterviewQuestionScore;
import com.arthmatic.shumelahire.entity.InterviewRecommendation;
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
        interview.setRecommendation(InterviewRecommendation.HIRE);

        when(interviewRepository.findById("interview-7")).thenReturn(Optional.of(interview));
        when(interviewFeedbackRepository.findByInterviewIdOrderBySubmittedAtDesc("interview-7")).thenReturn(List.of());
        when(interviewScoringService.computeSectionAverages("interview-7")).thenReturn(Map.of());

        byte[] pdf = service.generateSingleInterviewReportPdf("interview-7");

        assertThat(pdf).isNotEmpty();
        try (PDDocument document = Loader.loadPDF(pdf)) {
            assertThat(document.getNumberOfPages()).isEqualTo(1);
            String text = new PDFTextStripper().getText(document);
            // Register #118: a field list, not a fixed-width table row — the job title shows in
            // full ("Communications Specialist"), not truncated to "Communications Speci".
            assertThat(text).contains("Thandi Molefe", "Communications Specialist", "HIRE");
            assertThat(text).doesNotContain("Scheduled ");
        }
    }

    @Test
    @DisplayName("register #118: the summary is a field list without Interviewer or Scores — both already shown, per-panelist, in Per-Question Detail")
    void singleInterviewPdfSummaryOmitsInterviewerAndScores() throws Exception {
        Interview interview = interviewWithApplicant("interview-16", "Thandi");

        User panelist = new User();
        panelist.setFirstName("David");
        panelist.setLastName("Chen");

        when(interviewRepository.findById("interview-16")).thenReturn(Optional.of(interview));
        when(userRepository.findById("panelist-1")).thenReturn(Optional.of(panelist));
        when(interviewFeedbackRepository.findByInterviewIdOrderBySubmittedAtDesc("interview-16")).thenReturn(List.of());
        when(interviewScoringService.computeSectionAverages("interview-16")).thenReturn(Map.of());
        when(interviewScoringService.getScoresForInterview("interview-16")).thenReturn(List.of(
                questionScore("panelist-1", InterviewQuestionCategory.TECHNICAL, "Explain a rate limiter", 4, null)
        ));

        byte[] pdf = service.generateSingleInterviewReportPdf("interview-16");

        try (PDDocument document = Loader.loadPDF(pdf)) {
            String text = new PDFTextStripper().getText(document);
            assertThat(text).doesNotContain("INTERVIEWER", "SCORES");
            // David Chen still appears — as the real panelist named in Per-Question Detail, not a
            // summary-row "Interviewer" field.
            assertThat(text).contains("David Chen", "Per-Question Detail");
        }
    }

    @Test
    @DisplayName("register #117: no candidateName on file falls back to a real Applicant fetch by id, not a blank name")
    void singleInterviewPdfFallsBackToRealApplicantWhenCandidateNameMissing() throws Exception {
        Applicant applicantStub = new Applicant();
        applicantStub.setId("applicant-1"); // an unhydrated stub — just an id, same shape the real repository returns

        Application application = new Application();
        application.setApplicant(applicantStub);
        application.setJobTitle("Product Manager");
        // Deliberately no candidateName set — the real data gap found on a live interview whose
        // report showed a blank applicant and a literal "null" in the subtitle.

        Applicant realApplicant = new Applicant();
        realApplicant.setId("applicant-1");
        realApplicant.setName("Zinhle");
        realApplicant.setSurname("Mthethwa");

        when(applicationRepository.findById("app-interview-13")).thenReturn(Optional.of(application));
        when(applicantRepository.findById("applicant-1")).thenReturn(Optional.of(realApplicant));

        Interview interview = new Interview();
        interview.setId("interview-13");
        interview.setApplicationId("app-interview-13");
        interview.setType(InterviewType.IN_PERSON);
        interview.setStatus(InterviewStatus.COMPLETED);
        interview.setScheduledAt(LocalDateTime.of(2026, 1, 1, 9, 0));

        when(interviewRepository.findById("interview-13")).thenReturn(Optional.of(interview));
        when(interviewFeedbackRepository.findByInterviewIdOrderBySubmittedAtDesc("interview-13")).thenReturn(List.of());
        when(interviewScoringService.computeSectionAverages("interview-13")).thenReturn(Map.of());

        byte[] pdf = service.generateSingleInterviewReportPdf("interview-13");

        try (PDDocument document = Loader.loadPDF(pdf)) {
            String text = new PDFTextStripper().getText(document);
            assertThat(text).contains("Zinhle Mthethwa");
            assertThat(text).doesNotContain("null");
        }
    }

    @Test
    @DisplayName("register #117: when neither a denormalised name nor a real Applicant resolves, the subtitle reads \"Candidate\", not a literal \"null\"")
    void singleInterviewPdfSubtitleFallsBackToCandidateWhenNothingResolves() throws Exception {
        Applicant applicantStub = new Applicant();
        applicantStub.setId("applicant-missing");

        Application application = new Application();
        application.setApplicant(applicantStub);
        application.setJobTitle("Product Manager");

        when(applicationRepository.findById("app-interview-14")).thenReturn(Optional.of(application));
        when(applicantRepository.findById("applicant-missing")).thenReturn(Optional.empty());

        Interview interview = new Interview();
        interview.setId("interview-14");
        interview.setApplicationId("app-interview-14");
        interview.setType(InterviewType.IN_PERSON);
        interview.setStatus(InterviewStatus.COMPLETED);
        interview.setScheduledAt(LocalDateTime.of(2026, 1, 1, 9, 0));

        when(interviewRepository.findById("interview-14")).thenReturn(Optional.of(interview));
        when(interviewFeedbackRepository.findByInterviewIdOrderBySubmittedAtDesc("interview-14")).thenReturn(List.of());
        when(interviewScoringService.computeSectionAverages("interview-14")).thenReturn(Map.of());

        byte[] pdf = service.generateSingleInterviewReportPdf("interview-14");

        try (PDDocument document = Loader.loadPDF(pdf)) {
            String text = new PDFTextStripper().getText(document);
            // Register #118: "Candidate" is the field-list APPLICANT value here too, and the
            // subtitle's fallback — both read the same resolveApplicantName/applicantLabel path.
            assertThat(text).contains("Candidate — Product Manager");
            assertThat(text).doesNotContain("null");
        }
    }

    private InterviewQuestionScore questionScore(String panelistId, InterviewQuestionCategory category,
                                                  String questionText, Integer score, String note) {
        InterviewQuestionScore s = new InterviewQuestionScore();
        s.setPanelistUserId(panelistId);
        s.setCategory(category);
        s.setQuestionTextSnapshot(questionText);
        s.setScore(score);
        s.setNote(note);
        return s;
    }

    @Test
    @DisplayName("register #114: the single-interview PDF carries each question's real score and write-up, grouped by panelist and category")
    void singleInterviewPdfIncludesPerQuestionDetail() throws Exception {
        Interview interview = interviewWithApplicant("interview-9", "Thandi");

        User panelist = new User();
        panelist.setFirstName("Nomvula");
        panelist.setLastName("Dlamini");

        when(interviewRepository.findById("interview-9")).thenReturn(Optional.of(interview));
        when(userRepository.findById("panelist-1")).thenReturn(Optional.of(panelist));
        when(interviewFeedbackRepository.findByInterviewIdOrderBySubmittedAtDesc("interview-9")).thenReturn(List.of());
        when(interviewScoringService.computeSectionAverages("interview-9")).thenReturn(Map.of());
        when(interviewScoringService.getScoresForInterview("interview-9")).thenReturn(List.of(
                questionScore("panelist-1", InterviewQuestionCategory.TECHNICAL,
                        "Explain how you would design a rate limiter", 4, "Solid grasp of token bucket."),
                questionScore("panelist-1", InterviewQuestionCategory.BEHAVIOURAL,
                        "Tell me about a conflict with a teammate", 5, null)
        ));

        byte[] pdf = service.generateSingleInterviewReportPdf("interview-9");

        try (PDDocument document = Loader.loadPDF(pdf)) {
            String text = new PDFTextStripper().getText(document);
            assertThat(text).contains(
                    "Per-Question Detail",
                    "Nomvula Dlamini",
                    "Technical",
                    "Behavioural",
                    "Explain how you would design a rate limiter",
                    "4 / 5",
                    "Solid grasp of token bucket.",
                    "Tell me about a conflict with a teammate",
                    "5 / 5");
        }
    }

    @Test
    @DisplayName("register #114: each panelist's scores are grouped under their own name, not interleaved")
    void singleInterviewPdfGroupsMultiplePanelistsSeparately() throws Exception {
        Interview interview = interviewWithApplicant("interview-10", "Thandi");

        User first = new User();
        first.setFirstName("Nomvula");
        first.setLastName("Dlamini");
        User second = new User();
        second.setFirstName("Sipho");
        second.setLastName("Mkhize");

        when(interviewRepository.findById("interview-10")).thenReturn(Optional.of(interview));
        when(userRepository.findById("panelist-1")).thenReturn(Optional.of(first));
        when(userRepository.findById("panelist-2")).thenReturn(Optional.of(second));
        when(interviewFeedbackRepository.findByInterviewIdOrderBySubmittedAtDesc("interview-10")).thenReturn(List.of());
        when(interviewScoringService.computeSectionAverages("interview-10")).thenReturn(Map.of());
        when(interviewScoringService.getScoresForInterview("interview-10")).thenReturn(List.of(
                questionScore("panelist-1", InterviewQuestionCategory.TECHNICAL, "Explain a rate limiter", 4, null),
                questionScore("panelist-2", InterviewQuestionCategory.TECHNICAL, "Explain a rate limiter", 2, "Thin answer.")
        ));

        byte[] pdf = service.generateSingleInterviewReportPdf("interview-10");

        try (PDDocument document = Loader.loadPDF(pdf)) {
            String text = new PDFTextStripper().getText(document);
            assertThat(text).contains("Nomvula Dlamini", "Sipho Mkhize", "4 / 5", "2 / 5", "Thin answer.");
        }
    }

    @Test
    @DisplayName("register #114: no Per-Question Detail section at all when the interview has no structured scores yet")
    void singleInterviewPdfOmitsDetailSectionWhenNoScores() throws Exception {
        Interview interview = interviewWithApplicant("interview-11", "Thandi");

        when(interviewRepository.findById("interview-11")).thenReturn(Optional.of(interview));
        when(interviewFeedbackRepository.findByInterviewIdOrderBySubmittedAtDesc("interview-11")).thenReturn(List.of());
        when(interviewScoringService.computeSectionAverages("interview-11")).thenReturn(Map.of());
        when(interviewScoringService.getScoresForInterview("interview-11")).thenReturn(List.of());

        byte[] pdf = service.generateSingleInterviewReportPdf("interview-11");

        try (PDDocument document = Loader.loadPDF(pdf)) {
            assertThat(document.getNumberOfPages()).isEqualTo(1);
            String text = new PDFTextStripper().getText(document);
            assertThat(text).doesNotContain("Per-Question Detail");
        }
    }

    @Test
    @DisplayName("register #114: a long enough set of write-ups spills onto a continued page rather than overflowing the first")
    void singleInterviewPdfOverflowsToContinuationPage() throws Exception {
        Interview interview = interviewWithApplicant("interview-12", "Thandi");

        User panelist = new User();
        panelist.setFirstName("Nomvula");
        panelist.setLastName("Dlamini");
        when(interviewRepository.findById("interview-12")).thenReturn(Optional.of(interview));
        when(userRepository.findById("panelist-1")).thenReturn(Optional.of(panelist));
        when(interviewFeedbackRepository.findByInterviewIdOrderBySubmittedAtDesc("interview-12")).thenReturn(List.of());
        when(interviewScoringService.computeSectionAverages("interview-12")).thenReturn(Map.of());

        String longNote = "This candidate gave a thorough and detailed answer covering many edge cases, "
                + "trade-offs between consistency and availability, and real production incidents they had "
                + "personally resolved in a previous role, with specific metrics and timelines included. ".repeat(3);
        List<InterviewQuestionScore> scores = new java.util.ArrayList<>();
        for (int i = 1; i <= 15; i++) {
            scores.add(questionScore("panelist-1", InterviewQuestionCategory.TECHNICAL,
                    "Technical question number " + i + " about a different aspect of the role", 4, longNote));
        }
        when(interviewScoringService.getScoresForInterview("interview-12")).thenReturn(scores);

        byte[] pdf = service.generateSingleInterviewReportPdf("interview-12");

        try (PDDocument document = Loader.loadPDF(pdf)) {
            assertThat(document.getNumberOfPages()).isGreaterThan(1);
            String text = new PDFTextStripper().getText(document);
            assertThat(text).contains("Per-Question Detail (continued)", "Page 2 of " + document.getNumberOfPages());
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
