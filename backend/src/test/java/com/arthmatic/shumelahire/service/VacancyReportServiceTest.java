package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.ApplicationStatus;
import com.arthmatic.shumelahire.entity.ShortlistScore;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.AuditLogDataRepository;
import com.arthmatic.shumelahire.repository.JobBoardPostingDataRepository;
import com.arthmatic.shumelahire.repository.ShortlistScoreDataRepository;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

/**
 * The shortlist-pack PDF rendered candidate contact details, a manual rating, and screening notes
 * — but never the auto-shortlist score a separate subsystem already computes for every candidate.
 * These cases pin that the pack now shows a scored candidate's breakdown, and shows an unscored
 * one honestly rather than silently omitting the section.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class VacancyReportServiceTest {

    @Mock
    private ApplicationDataRepository applicationRepository;

    @Mock
    private JobBoardPostingDataRepository jobBoardPostingRepository;

    @Mock
    private AuditLogDataRepository auditLogRepository;

    @Mock
    private ShortlistScoreDataRepository shortlistScoreRepository;

    private VacancyReportService service;

    @BeforeEach
    void setUp() {
        service = new VacancyReportService(applicationRepository, jobBoardPostingRepository,
                auditLogRepository, shortlistScoreRepository);
    }

    private Application application(String id, ApplicationStatus status, String applicantName) {
        Application app = new Application();
        app.setId(id);
        app.setJobTitle("Dealmaker");
        app.setStatus(status);
        Applicant applicant = new Applicant();
        applicant.setName(applicantName);
        applicant.setSurname("Candidate");
        applicant.setEmail(applicantName.toLowerCase() + "@example.com");
        app.setApplicant(applicant);
        return app;
    }

    private ShortlistScore score(double total, double skills, String aiSummary) {
        ShortlistScore score = new ShortlistScore();
        score.setTotalScore(total);
        score.setSkillsMatchScore(skills);
        score.setAiSummary(aiSummary);
        return score;
    }

    private String textOf(byte[] pdf) throws Exception {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return new PDFTextStripper().getText(document);
        }
    }

    @Test
    @DisplayName("a scored candidate's match score and AI summary are rendered into the pack")
    void rendersAScoredCandidate() throws Exception {
        Application app = application("app-1", ApplicationStatus.INTERVIEW_SCHEDULED, "Thandi");
        when(applicationRepository.findByJobId("job-1")).thenReturn(List.of(app));
        when(shortlistScoreRepository.findByApplicationId("app-1"))
                .thenReturn(Optional.of(score(87.0, 92.0, "Strong match on required skills and experience depth")));

        String text = textOf(service.generateShortlistPackPdf("job-1"));

        assertTrue(text.contains("Match Score"), "expected a Match Score section, got:\n" + text);
        assertTrue(text.contains("87/100"), "expected the overall score, got:\n" + text);
        assertTrue(text.contains("92/100"), "expected the skills-match score, got:\n" + text);
        assertTrue(text.contains("Strong match on required skills"), "expected the AI summary, got:\n" + text);
    }

    @Test
    @DisplayName("an unscored candidate shows 'Not yet scored' rather than omitting the section")
    void rendersAnUnscoredCandidateHonestly() throws Exception {
        Application app = application("app-2", ApplicationStatus.OFFERED, "Sipho");
        when(applicationRepository.findByJobId("job-1")).thenReturn(List.of(app));
        when(shortlistScoreRepository.findByApplicationId("app-2")).thenReturn(Optional.empty());

        String text = textOf(service.generateShortlistPackPdf("job-1"));

        assertTrue(text.contains("Match Score"), "expected the section heading even when unscored, got:\n" + text);
        assertTrue(text.contains("Not yet scored"), "expected the honest placeholder, got:\n" + text);
    }

    @Test
    @DisplayName("a missing score never fails the page for the rest of the candidate's detail")
    void missingScoreDoesNotBreakTheRestOfThePage() throws Exception {
        Application app = application("app-3", ApplicationStatus.OFFER_ACCEPTED, "Lerato");
        when(applicationRepository.findByJobId("job-1")).thenReturn(List.of(app));
        when(shortlistScoreRepository.findByApplicationId("app-3")).thenReturn(Optional.empty());

        String text = textOf(service.generateShortlistPackPdf("job-1"));

        assertTrue(text.contains("Lerato"), "expected the candidate's own detail to still render, got:\n" + text);
    }
}
