package com.arthmatic.shumelahire.service.scoring;

import com.arthmatic.shumelahire.dto.CandidateComparisonResponse;
import com.arthmatic.shumelahire.dto.CandidateComparisonResponse.CandidateRow;
import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.Interview;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.PsychometricAssessment;
import com.arthmatic.shumelahire.entity.PsychometricAssessmentStatus;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.ShortlistScore;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.InterviewDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.repository.PsychometricAssessmentDataRepository;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.repository.ShortlistScoreDataRepository;
import com.arthmatic.shumelahire.service.AuditLogService;
import com.arthmatic.shumelahire.service.InterviewScoringService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.offset;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Grounded in the real IDC "TA Integrated Matrix" template: weighted Overall Score across
 * Qualifications/Experience/Assessments/Interview, band-dependent weights, and the same
 * exclude-and-redistribute discipline {@code ScoreCard} uses for a category with no data yet.
 */
@ExtendWith(MockitoExtension.class)
class CandidateComparisonServiceTest {

    @Mock private RequisitionDataRepository requisitionRepository;
    @Mock private JobPostingDataRepository jobPostingRepository;
    @Mock private ApplicationDataRepository applicationRepository;
    @Mock private ApplicantDataRepository applicantRepository;
    @Mock private InterviewDataRepository interviewRepository;
    @Mock private ShortlistScoreDataRepository shortlistScoreRepository;
    @Mock private PsychometricAssessmentDataRepository psychometricAssessmentRepository;
    @Mock private InterviewScoringService interviewScoringService;
    @Mock private AuditLogService auditLogService;
    @Mock private com.arthmatic.shumelahire.service.RequisitionTeamNotifier requisitionTeamNotifier;

    @InjectMocks
    private CandidateComparisonService service;

    private Requisition requisition;
    private JobPosting posting;

    @BeforeEach
    void setUp() {
        requisition = new Requisition();
        requisition.setId("req-1");
        requisition.setJobTitle("Investment Analyst");

        posting = new JobPosting();
        posting.setId("posting-1");
        posting.setRequisitionId("req-1");

        org.mockito.Mockito.lenient().when(requisitionRepository.findById("req-1")).thenReturn(Optional.of(requisition));
        org.mockito.Mockito.lenient().when(jobPostingRepository.findByRequisitionIdIn(List.of("req-1"))).thenReturn(List.of(posting));
    }

    private Application applicationWithInterview(String applicationId, String applicantId, String name) {
        Applicant applicant = new Applicant();
        applicant.setId(applicantId);
        applicant.setName(name);
        applicant.setSurname("Candidate");
        applicant.setGender("Female");
        applicant.setRace("African");

        Application application = new Application();
        application.setId(applicationId);
        application.setApplicant(applicant);
        application.setCandidateName(name + " Candidate");

        when(applicantRepository.findById(applicantId)).thenReturn(Optional.of(applicant));

        Interview interview = new Interview();
        interview.setId("interview-" + applicationId);
        interview.setApplicationId(applicationId);
        when(interviewRepository.findByApplicationId(applicationId)).thenReturn(List.of(interview));

        return application;
    }

    @Test
    @DisplayName("only candidates with at least one interview are included")
    void excludesCandidatesNeverInterviewed() {
        Application interviewed = applicationWithInterview("app-1", "applicant-1", "Thandiwe");

        Application neverInterviewed = new Application();
        neverInterviewed.setId("app-2");
        Applicant other = new Applicant();
        other.setId("applicant-2");
        neverInterviewed.setApplicant(other);
        when(interviewRepository.findByApplicationId("app-2")).thenReturn(List.of());

        when(applicationRepository.findByJobPostingIdOrderBySubmittedAtDesc("posting-1"))
                .thenReturn(List.of(interviewed, neverInterviewed));
        when(shortlistScoreRepository.findByApplicationId(anyString())).thenReturn(Optional.empty());
        when(psychometricAssessmentRepository.findByApplicationIdOrderByCreatedAtDesc(anyString()))
                .thenReturn(List.of());
        when(interviewScoringService.computeOverallInterviewScore(anyString()))
                .thenReturn(new InterviewScoringService.OverallInterviewScore(null, 0, 1));

        CandidateComparisonResponse response = service.getComparison("req-1");

        assertThat(response.getCandidates()).hasSize(1);
        assertThat(response.getCandidates().get(0).applicationId()).isEqualTo("app-1");
    }

    @Test
    @DisplayName("weighted Overall Score combines all four categories for the STANDARD band")
    void overallScoreCombinesAllFourCategories() {
        requisition.setOccupationalLevel("Skilled Technical");
        Application application = applicationWithInterview("app-1", "applicant-1", "Thandiwe");
        when(applicationRepository.findByJobPostingIdOrderBySubmittedAtDesc("posting-1"))
                .thenReturn(List.of(application));

        ShortlistScore shortlistScore = new ShortlistScore();
        shortlistScore.setEducationScore(80.0);   // -> 0.80 fraction
        shortlistScore.setExperienceScore(60.0);  // -> 0.60 fraction
        when(shortlistScoreRepository.findByApplicationId("app-1")).thenReturn(Optional.of(shortlistScore));

        PsychometricAssessment assessment = new PsychometricAssessment();
        assessment.setStatus(PsychometricAssessmentStatus.COMPLETED);
        assessment.setScore(4); // -> 0.80 fraction
        when(psychometricAssessmentRepository.findByApplicationIdOrderByCreatedAtDesc("app-1"))
                .thenReturn(List.of(assessment));

        when(interviewScoringService.computeOverallInterviewScore("app-1"))
                .thenReturn(new InterviewScoringService.OverallInterviewScore(4.0, 5, 1)); // -> 0.80 fraction

        CandidateComparisonResponse response = service.getComparison("req-1");

        // STANDARD band: Qual 10%, Exp 25%, Assess 20%, Interview 45% — every fraction here is 0.80
        // except Experience (0.60), so Overall = 0.80*0.10 + 0.60*0.25 + 0.80*0.20 + 0.80*0.45 = 0.75
        CandidateRow row = response.getCandidates().get(0);
        assertThat(row.overallScorePercent()).isCloseTo(75.0, offset(0.01));
        assertThat(row.recommendationBand()).isEqualTo(RecommendationBand.RECOMMENDED);
        assertThat(row.scoredWeightFraction()).isCloseTo(1.0, offset(0.0001));
    }

    @Test
    @DisplayName("a category with no data yet is excluded and its weight redistributed, not zero-filled")
    void missingCategoryIsExcludedNotZeroFilled() {
        Application application = applicationWithInterview("app-1", "applicant-1", "Thandiwe");
        when(applicationRepository.findByJobPostingIdOrderBySubmittedAtDesc("posting-1"))
                .thenReturn(List.of(application));
        when(shortlistScoreRepository.findByApplicationId("app-1")).thenReturn(Optional.empty());
        when(psychometricAssessmentRepository.findByApplicationIdOrderByCreatedAtDesc("app-1"))
                .thenReturn(List.of());
        when(interviewScoringService.computeOverallInterviewScore("app-1"))
                .thenReturn(new InterviewScoringService.OverallInterviewScore(5.0, 3, 1)); // -> 1.0 fraction

        CandidateComparisonResponse response = service.getComparison("req-1");

        CandidateRow row = response.getCandidates().get(0);
        assertThat(row.qualifications().available()).isFalse();
        assertThat(row.experience().available()).isFalse();
        assertThat(row.assessments().available()).isFalse();
        assertThat(row.interview().available()).isTrue();
        // Only Interview (45% of STANDARD weights) is available, at fraction 1.0 — redistributed
        // across just that weight, the Overall Score is 100%, not a deflated number from the
        // three missing categories counting as zero.
        assertThat(row.overallScorePercent()).isCloseTo(100.0, offset(0.01));
        assertThat(row.scoredWeightFraction()).isCloseTo(0.45, offset(0.0001));
    }

    @Test
    @DisplayName("overall score is null, not a fabricated zero, when nothing is scorable at all")
    void nullWhenNothingScorable() {
        Application application = applicationWithInterview("app-1", "applicant-1", "Thandiwe");
        when(applicationRepository.findByJobPostingIdOrderBySubmittedAtDesc("posting-1"))
                .thenReturn(List.of(application));
        when(shortlistScoreRepository.findByApplicationId("app-1")).thenReturn(Optional.empty());
        when(psychometricAssessmentRepository.findByApplicationIdOrderByCreatedAtDesc("app-1"))
                .thenReturn(List.of());
        when(interviewScoringService.computeOverallInterviewScore("app-1"))
                .thenReturn(new InterviewScoringService.OverallInterviewScore(null, 0, 1));

        CandidateComparisonResponse response = service.getComparison("req-1");

        CandidateRow row = response.getCandidates().get(0);
        assertThat(row.overallScorePercent()).isNull();
        assertThat(row.recommendationBand()).isNull();
    }

    @Test
    @DisplayName("band weighting is flagged as defaulted when occupationalLevel is unset")
    void bandDefaultedFlagWhenOccupationalLevelMissing() {
        when(applicationRepository.findByJobPostingIdOrderBySubmittedAtDesc("posting-1")).thenReturn(List.of());

        CandidateComparisonResponse response = service.getComparison("req-1");

        assertThat(response.isBandWeightingDefaulted()).isTrue();
        assertThat(response.getBand()).isEqualTo(RequisitionBand.STANDARD);
    }

    @Test
    @DisplayName("marking preferred requires a non-blank justification")
    void markPreferredRequiresJustification() {
        assertThrows(IllegalArgumentException.class,
                () -> service.markPreferred("req-1", "app-1", "  ", "user-1", "Jane HR"));
    }

    @Test
    @DisplayName("marking preferred persists the decision, audits it, and notifies the requisition team")
    void markPreferredPersistsDecision() {
        Applicant applicant = new Applicant();
        applicant.setName("Zinhle");
        applicant.setSurname("Mthethwa");
        Application application = new Application();
        application.setId("app-1");
        application.setApplicant(applicant);
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(application));
        when(requisitionRepository.save(requisition)).thenReturn(requisition);

        Requisition result = service.markPreferred("req-1", "app-1", "Strongest technical interview", "user-1", "Jane HR");

        assertThat(result.getPreferredApplicationId()).isEqualTo("app-1");
        assertThat(result.getPreferredCandidateJustification()).isEqualTo("Strongest technical interview");
        assertThat(result.getPreferredCandidateMarkedBy()).isEqualTo("Jane HR");
        assertThat(result.getPreferredCandidateMarkedAt()).isNotNull();
        verify(auditLogService).saveLog(org.mockito.ArgumentMatchers.eq("user-1"),
                org.mockito.ArgumentMatchers.eq("REQUISITION_PREFERRED_CANDIDATE_MARKED"),
                anyString(), anyString(), anyString());
        verify(requisitionTeamNotifier).preferredCandidateMarked(result, "Zinhle Mthethwa");
    }

    @Test
    @DisplayName("marking preferred falls back to \"Candidate\" in the notification when the name can't be resolved")
    void markPreferredNotifiesWithFallbackName() {
        Application application = new Application();
        application.setId("app-1");
        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(application));
        when(requisitionRepository.save(requisition)).thenReturn(requisition);

        service.markPreferred("req-1", "app-1", "Strongest technical interview", "user-1", "Jane HR");

        verify(requisitionTeamNotifier).preferredCandidateMarked(requisition, "Candidate");
    }

    @Test
    @DisplayName("clearing preferred resets every field")
    void clearPreferredResetsFields() {
        requisition.setPreferredApplicationId("app-1");
        requisition.setPreferredCandidateJustification("Strongest technical interview");
        requisition.setPreferredCandidateMarkedBy("Jane HR");
        when(requisitionRepository.save(requisition)).thenReturn(requisition);

        Requisition result = service.clearPreferred("req-1", "user-1");

        assertThat(result.getPreferredApplicationId()).isNull();
        assertThat(result.getPreferredCandidateJustification()).isNull();
        assertThat(result.getPreferredCandidateMarkedBy()).isNull();
        assertThat(result.getPreferredCandidateMarkedAt()).isNull();
    }
}
