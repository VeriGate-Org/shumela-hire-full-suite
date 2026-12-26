package com.arthmatic.shumelahire.service.scoring;

import com.arthmatic.shumelahire.dto.CandidateComparisonResponse;
import com.arthmatic.shumelahire.dto.CandidateComparisonResponse.CandidateRow;
import com.arthmatic.shumelahire.dto.CandidateComparisonResponse.CategoryScore;
import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Application;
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
import com.arthmatic.shumelahire.service.RequisitionTeamNotifier;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Side-by-side candidate comparison and the Overall Score behind it — grounded directly in the
 * real IDC "TA Integrated Matrix" template (four weighted categories, band-dependent weights,
 * a candidate's Overall Score excluding and redistributing across whatever can't yet be judged,
 * same discipline {@link com.arthmatic.shumelahire.service.shortlisting.ScoreCard} already uses
 * for shortlisting). Answers the question ShumelaHire had no view for at all: who was interviewed
 * for this requisition, and how do they compare.
 */
@Service
@Transactional
public class CandidateComparisonService {

    private static final String ENTITY_TYPE = "REQUISITION";

    @Autowired
    private RequisitionDataRepository requisitionRepository;

    @Autowired
    private JobPostingDataRepository jobPostingRepository;

    @Autowired
    private ApplicationDataRepository applicationRepository;

    @Autowired
    private ApplicantDataRepository applicantRepository;

    @Autowired
    private InterviewDataRepository interviewRepository;

    @Autowired
    private ShortlistScoreDataRepository shortlistScoreRepository;

    @Autowired
    private PsychometricAssessmentDataRepository psychometricAssessmentRepository;

    @Autowired
    private InterviewScoringService interviewScoringService;

    @Autowired
    private AuditLogService auditLogService;

    @Autowired
    private RequisitionTeamNotifier requisitionTeamNotifier;

    @Transactional(readOnly = true)
    public CandidateComparisonResponse getComparison(String requisitionId) {
        Requisition requisition = requisitionRepository.findById(requisitionId)
                .orElseThrow(() -> new IllegalArgumentException("Requisition not found: " + requisitionId));

        RequisitionBand band = RequisitionBand.fromOccupationalLevel(requisition.getOccupationalLevel());
        RequisitionBandWeights.Weights weights = RequisitionBandWeights.forBand(band);

        List<Application> applications = applicationsForRequisition(requisitionId);

        // Batch-hydrate applicants for the EE block — one findById per distinct applicant, not
        // per application, the same convention ApplicationService.resolveRequisitionIds uses.
        Set<String> applicantIds = applications.stream()
                .map(Application::getApplicant)
                .filter(Objects::nonNull)
                .map(Applicant::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<String, Applicant> applicantsById = new HashMap<>();
        for (String applicantId : applicantIds) {
            applicantRepository.findById(applicantId).ifPresent(a -> applicantsById.put(applicantId, a));
        }

        List<CandidateRow> rows = new ArrayList<>();
        for (Application application : applications) {
            rows.add(buildRow(application, applicantsById, weights, requisition.getPreferredApplicationId()));
        }

        CandidateComparisonResponse response = new CandidateComparisonResponse();
        response.setRequisitionId(requisitionId);
        response.setJobTitle(requisition.getJobTitle());
        response.setBand(band);
        response.setQualificationsWeight(weights.qualifications());
        response.setExperienceWeight(weights.experience());
        response.setAssessmentsWeight(weights.assessments());
        response.setInterviewWeight(weights.interview());
        response.setBandWeightingDefaulted(requisition.getOccupationalLevel() == null);
        response.setCandidates(rows);
        response.setPreferredApplicationId(requisition.getPreferredApplicationId());
        response.setPreferredCandidateJustification(requisition.getPreferredCandidateJustification());
        response.setPreferredCandidateMarkedBy(requisition.getPreferredCandidateMarkedBy());
        response.setPreferredCandidateMarkedAt(requisition.getPreferredCandidateMarkedAt());
        return response;
    }

    /** Every application raised against this requisition's job postings that has at least one
     *  interview on file — "all the candidates that were interviewed," not every applicant. */
    private List<Application> applicationsForRequisition(String requisitionId) {
        List<JobPosting> postings = jobPostingRepository.findByRequisitionIdIn(List.of(requisitionId));
        List<Application> candidates = postings.stream()
                .flatMap(posting -> applicationRepository
                        .findByJobPostingIdOrderBySubmittedAtDesc(posting.getId()).stream())
                .toList();

        List<Application> interviewed = new ArrayList<>();
        for (Application application : candidates) {
            if (!interviewRepository.findByApplicationId(application.getId()).isEmpty()) {
                interviewed.add(application);
            }
        }
        return interviewed;
    }

    private CandidateRow buildRow(Application application, Map<String, Applicant> applicantsById,
                                   RequisitionBandWeights.Weights weights, String preferredApplicationId) {
        Applicant applicant = application.getApplicant() != null
                ? applicantsById.get(application.getApplicant().getId()) : null;

        ShortlistScore shortlistScore = shortlistScoreRepository.findByApplicationId(application.getId()).orElse(null);
        CategoryScore qualifications = categoryFromPercentScore(
                shortlistScore != null ? shortlistScore.getEducationScore() : null,
                weights.qualifications(), "no shortlist education score on file yet");
        CategoryScore experience = categoryFromPercentScore(
                shortlistScore != null ? shortlistScore.getExperienceScore() : null,
                weights.experience(), "no shortlist experience score on file yet");

        Integer assessmentScore = psychometricAssessmentRepository
                .findByApplicationIdOrderByCreatedAtDesc(application.getId()).stream()
                .filter(a -> a.getStatus() == PsychometricAssessmentStatus.COMPLETED && a.getScore() != null)
                .map(PsychometricAssessment::getScore)
                .findFirst().orElse(null);
        CategoryScore assessments = categoryFromFivePointScore(assessmentScore, weights.assessments(),
                "no completed, scored psychometric assessment on file yet");

        InterviewScoringService.OverallInterviewScore interviewScore =
                interviewScoringService.computeOverallInterviewScore(application.getId());
        CategoryScore interview = categoryFromFivePointAverage(interviewScore.average(), weights.interview(),
                "no per-question interview scores recorded yet");

        double liveWeight = sumAvailableWeight(qualifications, experience, assessments, interview);
        Double overallScorePercent = null;
        if (liveWeight > 0) {
            double weightedSum = weightedFraction(qualifications) + weightedFraction(experience)
                    + weightedFraction(assessments) + weightedFraction(interview);
            overallScorePercent = (weightedSum / liveWeight) * 100.0;
        }

        return new CandidateRow(
                application.getId(),
                application.resolveCandidateName(),
                applicant != null ? applicant.getGender() : null,
                applicant != null ? applicant.getRace() : null,
                applicant != null ? applicant.getDisabilityStatus() : null,
                qualifications, experience, assessments, interview,
                overallScorePercent,
                overallScorePercent != null ? RecommendationBand.fromOverallScorePercent(overallScorePercent) : null,
                liveWeight,
                application.getId().equals(preferredApplicationId));
    }

    private static CategoryScore categoryFromPercentScore(Double score, double weight, String unavailableReason) {
        if (score == null) return new CategoryScore(null, "0-100", weight, false, unavailableReason);
        return new CategoryScore(score, "0-100", weight, true, null);
    }

    private static CategoryScore categoryFromFivePointScore(Integer score, double weight, String unavailableReason) {
        if (score == null) return new CategoryScore(null, "1-5", weight, false, unavailableReason);
        return new CategoryScore(score.doubleValue(), "1-5", weight, true, null);
    }

    private static CategoryScore categoryFromFivePointAverage(Double average, double weight, String unavailableReason) {
        if (average == null) return new CategoryScore(null, "1-5", weight, false, unavailableReason);
        return new CategoryScore(average, "1-5", weight, true, null);
    }

    /** This category's fraction of its own scale (0-1) as a share of the Overall Score — 0 when
     *  unavailable, since {@link #sumAvailableWeight} already excludes it from the denominator. */
    private static double weightedFraction(CategoryScore category) {
        if (!category.available()) return 0;
        double max = "0-100".equals(category.rawScale()) ? 100.0 : 5.0;
        return (category.rawValue() / max) * category.weight();
    }

    private static double sumAvailableWeight(CategoryScore... categories) {
        double sum = 0;
        for (CategoryScore category : categories) {
            if (category.available()) sum += category.weight();
        }
        return sum;
    }

    public Requisition markPreferred(String requisitionId, String applicationId, String justification,
                                      String actorUserId, String actorName) {
        if (justification == null || justification.isBlank()) {
            throw new IllegalArgumentException("A justification is required to mark a preferred candidate");
        }
        Requisition requisition = requisitionRepository.findById(requisitionId)
                .orElseThrow(() -> new IllegalArgumentException("Requisition not found: " + requisitionId));
        Application application = applicationRepository.findById(applicationId)
                .orElseThrow(() -> new IllegalArgumentException("Application not found: " + applicationId));

        requisition.setPreferredApplicationId(applicationId);
        requisition.setPreferredCandidateJustification(justification);
        requisition.setPreferredCandidateMarkedBy(actorName != null ? actorName : actorUserId);
        requisition.setPreferredCandidateMarkedAt(LocalDateTime.now());
        Requisition saved = requisitionRepository.save(requisition);

        auditLogService.saveLog(actorUserId, "REQUISITION_PREFERRED_CANDIDATE_MARKED", ENTITY_TYPE, requisitionId,
                String.format("Marked application %s as the preferred candidate: %s", applicationId, justification));

        String candidateName = application.resolveCandidateName();
        requisitionTeamNotifier.preferredCandidateMarked(saved,
                candidateName != null && !candidateName.isBlank() ? candidateName : "Candidate");
        return saved;
    }

    public Requisition clearPreferred(String requisitionId, String actorUserId) {
        Requisition requisition = requisitionRepository.findById(requisitionId)
                .orElseThrow(() -> new IllegalArgumentException("Requisition not found: " + requisitionId));

        requisition.setPreferredApplicationId(null);
        requisition.setPreferredCandidateJustification(null);
        requisition.setPreferredCandidateMarkedBy(null);
        requisition.setPreferredCandidateMarkedAt(null);
        Requisition saved = requisitionRepository.save(requisition);

        auditLogService.saveLog(actorUserId, "REQUISITION_PREFERRED_CANDIDATE_CLEARED", ENTITY_TYPE, requisitionId,
                "Preferred candidate decision cleared");
        return saved;
    }
}
