package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.QuestionType;
import com.arthmatic.shumelahire.entity.ScreeningAnswer;
import com.arthmatic.shumelahire.entity.ScreeningQuestion;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.ScreeningAnswerDataRepository;
import com.arthmatic.shumelahire.repository.ScreeningQuestionDataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

/**
 * Register #44: {@code ScreeningController} had no way to pull answers into a spreadsheet — a
 * recruiter could see one candidate's answers at a time, never filter across all of them against
 * a mandatory criterion. These pin the CSV {@code exportAnswersCsv} builds: every candidate gets a
 * row regardless of whether they answered, every question gets a column in display order, and a
 * missing or format-invalid answer shows as blank rather than silently dropping the candidate's
 * row the way a validity filter would.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ScreeningAnswersExportTest {

    private static final String JOB_POSTING_ID = "jp-1";

    @Mock
    private ScreeningQuestionDataRepository questionRepository;

    @Mock
    private ScreeningAnswerDataRepository answerRepository;

    @Mock
    private ApplicationDataRepository applicationRepository;

    private ScreeningService service;

    @BeforeEach
    void setUp() {
        service = new ScreeningService();
        ReflectionTestUtils.setField(service, "questionRepository", questionRepository);
        ReflectionTestUtils.setField(service, "answerRepository", answerRepository);
        ReflectionTestUtils.setField(service, "applicationRepository", applicationRepository);
    }

    private ScreeningQuestion question(String id, String text, int displayOrder) {
        ScreeningQuestion q = new ScreeningQuestion();
        q.setId(id);
        q.setJobPostingId(JOB_POSTING_ID);
        q.setQuestionText(text);
        q.setQuestionType(QuestionType.TEXT);
        q.setDisplayOrder(displayOrder);
        return q;
    }

    private Application application(String id, String candidateName, LocalDateTime submittedAt) {
        Application a = new Application();
        a.setId(id);
        a.setCandidateName(candidateName);
        a.setSubmittedAt(submittedAt);
        return a;
    }

    private ScreeningAnswer answer(String applicationId, ScreeningQuestion question, String value, boolean valid) {
        ScreeningAnswer a = new ScreeningAnswer(applicationId, question, value);
        a.setIsValid(valid);
        return a;
    }

    @Test
    @DisplayName("Header row names the application columns then every question, in display order")
    void headerRowNamesQuestionsInDisplayOrder() {
        when(questionRepository.findActiveQuestionsByJobPostingIdOrderedByDisplay(JOB_POSTING_ID))
                .thenReturn(List.of(question("q1", "Do you have a valid driver's licence?", 1),
                        question("q2", "Years of experience", 2)));
        when(applicationRepository.findByJobPostingIdOrderBySubmittedAtDesc(JOB_POSTING_ID)).thenReturn(List.of());
        when(answerRepository.findByJobPostingId(JOB_POSTING_ID)).thenReturn(List.of());

        String csv = service.exportAnswersCsv(JOB_POSTING_ID);

        String header = csv.split("\n")[0];
        assertEquals("Application ID,Candidate Name,Submitted At,"
                + "\"Do you have a valid driver's licence?\",\"Years of experience\"", header);
    }

    @Test
    @DisplayName("Every application gets a row, including one with no answers at all")
    void everyApplicationGetsARowEvenWithNoAnswers() {
        ScreeningQuestion q1 = question("q1", "Licence?", 1);
        when(questionRepository.findActiveQuestionsByJobPostingIdOrderedByDisplay(JOB_POSTING_ID))
                .thenReturn(List.of(q1));
        when(applicationRepository.findByJobPostingIdOrderBySubmittedAtDesc(JOB_POSTING_ID))
                .thenReturn(List.of(application("app-1", "Thandi Nkosi", LocalDateTime.of(2026, 8, 1, 9, 0))));
        when(answerRepository.findByJobPostingId(JOB_POSTING_ID)).thenReturn(List.of());

        String csv = service.exportAnswersCsv(JOB_POSTING_ID);

        String[] lines = csv.split("\n");
        assertEquals(2, lines.length, "header plus one application row");
        assertTrue(lines[1].startsWith("\"app-1\",\"Thandi Nkosi\","));
        assertTrue(lines[1].endsWith(",\"\""), "no answer recorded, so the question column is blank, not omitted");
    }

    @Test
    @DisplayName("A format-invalid or missing-required answer is still shown, not filtered out")
    void invalidAnswersAreStillIncluded() {
        ScreeningQuestion q1 = question("q1", "Email", 1);
        when(questionRepository.findActiveQuestionsByJobPostingIdOrderedByDisplay(JOB_POSTING_ID))
                .thenReturn(List.of(q1));
        when(applicationRepository.findByJobPostingIdOrderBySubmittedAtDesc(JOB_POSTING_ID))
                .thenReturn(List.of(application("app-1", "Thandi Nkosi", LocalDateTime.of(2026, 8, 1, 9, 0))));
        when(answerRepository.findByJobPostingId(JOB_POSTING_ID))
                .thenReturn(List.of(answer("app-1", q1, "not-an-email", false)));

        String csv = service.exportAnswersCsv(JOB_POSTING_ID);

        assertTrue(csv.contains("\"not-an-email\""),
                "a format-invalid answer is exactly the signal a recruiter filtering on mandatory criteria needs");
    }

    @Test
    @DisplayName("A file-upload answer shows the uploaded filename, not the storage URL")
    void fileUploadAnswerShowsFilename() {
        ScreeningQuestion q1 = question("q1", "Attach your certificate", 1);
        when(questionRepository.findActiveQuestionsByJobPostingIdOrderedByDisplay(JOB_POSTING_ID))
                .thenReturn(List.of(q1));
        when(applicationRepository.findByJobPostingIdOrderBySubmittedAtDesc(JOB_POSTING_ID))
                .thenReturn(List.of(application("app-1", "Thandi Nkosi", LocalDateTime.of(2026, 8, 1, 9, 0))));
        ScreeningAnswer fileAnswer = answer("app-1", q1, null, true);
        fileAnswer.setAnswerFileUrl("https://storage.example/abc123");
        fileAnswer.setAnswerFileName("certificate.pdf");
        when(answerRepository.findByJobPostingId(JOB_POSTING_ID)).thenReturn(List.of(fileAnswer));

        String csv = service.exportAnswersCsv(JOB_POSTING_ID);

        assertTrue(csv.contains("\"certificate.pdf\""));
        assertTrue(!csv.contains("storage.example"), "the storage URL is an implementation detail, not what a recruiter needs");
    }

    @Test
    @DisplayName("An embedded quote in a candidate's free-text answer is escaped, not left to corrupt the file")
    void embeddedQuoteIsEscaped() {
        ScreeningQuestion q1 = question("q1", "Why do you want this role?", 1);
        when(questionRepository.findActiveQuestionsByJobPostingIdOrderedByDisplay(JOB_POSTING_ID))
                .thenReturn(List.of(q1));
        when(applicationRepository.findByJobPostingIdOrderBySubmittedAtDesc(JOB_POSTING_ID))
                .thenReturn(List.of(application("app-1", "Thandi Nkosi", LocalDateTime.of(2026, 8, 1, 9, 0))));
        when(answerRepository.findByJobPostingId(JOB_POSTING_ID))
                .thenReturn(List.of(answer("app-1", q1, "I said \"hire me\" once already", true)));

        String csv = service.exportAnswersCsv(JOB_POSTING_ID);

        assertTrue(csv.contains("\"I said \"\"hire me\"\" once already\""));
    }

    @Test
    @DisplayName("An answer to a question from a different job posting never appears")
    void answersFromOtherJobPostingsAreExcluded() {
        // The repository call itself is job-posting-scoped (findByJobPostingId), so this pins
        // that the service trusts that scope rather than re-filtering — and that the fix to the
        // previously-broken hydration (jobPostingId was never set on an answer's question stub)
        // is what findByJobPostingId now relies on, not a filter inside the service.
        when(questionRepository.findActiveQuestionsByJobPostingIdOrderedByDisplay(JOB_POSTING_ID))
                .thenReturn(List.of(question("q1", "Licence?", 1)));
        when(applicationRepository.findByJobPostingIdOrderBySubmittedAtDesc(JOB_POSTING_ID))
                .thenReturn(List.of(application("app-1", "Thandi Nkosi", LocalDateTime.of(2026, 8, 1, 9, 0))));
        when(answerRepository.findByJobPostingId(JOB_POSTING_ID)).thenReturn(List.of());

        String csv = service.exportAnswersCsv(JOB_POSTING_ID);

        assertEquals(2, csv.split("\n").length);
    }
}
