package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.ApplicationStatus;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.ShortlistApprovalStatus;
import com.arthmatic.shumelahire.entity.ShortlistScore;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.entity.Document;
import com.arthmatic.shumelahire.repository.DocumentDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.repository.ShortlistScoreDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import com.arthmatic.shumelahire.service.shortlisting.CandidateScoring;
import com.arthmatic.shumelahire.service.shortlisting.CandidateScoring.Dimension;
import com.arthmatic.shumelahire.service.shortlisting.ScoreCard;
import com.arthmatic.shumelahire.service.ai.AiService;
import com.arthmatic.shumelahire.service.ai.features.CvScreeningAiService;
import com.arthmatic.shumelahire.dto.ai.CvScreeningDto.CvScreeningResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class ShortlistingService {

    private static final Logger logger = LoggerFactory.getLogger(ShortlistingService.class);

    /**
     * Optional so a deployment with no retention policy is not a wiring failure, and so services
     * constructed directly in unit tests do not need it. Guarded at every call site.
     */
    @Autowired(required = false)
    private TalentPoolRetentionService talentPoolRetentionService;

    private static final double SKILLS_WEIGHT = 0.30;
    private static final double EXPERIENCE_WEIGHT = 0.25;
    private static final double EDUCATION_WEIGHT = 0.20;
    private static final double SCREENING_WEIGHT = 0.15;
    private static final double KEYWORD_WEIGHT = 0.10;

    @Autowired
    private ShortlistScoreDataRepository shortlistScoreRepository;

    @Autowired
    private ApplicationDataRepository applicationRepository;

    @Autowired
    private JobPostingDataRepository jobPostingRepository;

    @Autowired
    private NotificationService notificationService;

    @Autowired
    private AuditLogService auditLogService;

    @Autowired
    private ApplicationLifecycleGuard applicationLifecycleGuard;

    @Autowired
    private DocumentDataRepository documentRepository;

    @Autowired
    private ApplicantDataRepository applicantRepository;

    @Autowired
    private UserDataRepository userRepository;

    @Autowired
    private RequisitionDataRepository requisitionRepository;

    @Autowired(required = false)
    private CvScreeningAiService cvScreeningAiService;

    @Autowired(required = false)
    private AiService aiService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Transactional
    public ShortlistScore calculateScore(String applicationId) {
        Application application = applicationRepository.findById(applicationId)
            .orElseThrow(() -> new RuntimeException("Application not found: " + applicationId));

        // The vacancy is half the comparison. Loading it is the whole point of this rewrite:
        // previously nothing about the role reached the scoring at all, so every dimension
        // returned a constant and two candidates for different jobs scored identically.
        JobPosting posting = application.getJobPostingId() == null ? null
            : jobPostingRepository.findById(application.getJobPostingId()).orElse(null);

        return calculateScore(application, posting);
    }

    /** Scores one application against its vacancy. Package-visible so callers can batch the load. */
    @Transactional
    public ShortlistScore calculateScore(Application application, JobPosting posting) {
        return calculateScore(application, posting, true);
    }

    /**
     * Scores one application, optionally running the AI screening pass.
     *
     * <p>{@code withAi=false} exists because AI enrichment is a per-candidate model call taking
     * ten to twenty-five seconds, and the bulk path runs it once per applicant. That was invisible
     * while almost nobody had a CV — {@code enrichWithAi} returns immediately when there is no text
     * to screen, so scoring a whole vacancy took milliseconds. Once every candidate had a CV
     * attached, the same call became dozens of serial model invocations and both
     * {@code /calculate} and {@code /auto-shortlist} began returning 504 from the gateway, on a
     * vacancy with as few as six applicants.
     *
     * <p>Splitting them is also the right shape rather than merely the fast one. The deterministic
     * score is arithmetic over skills, experience, education, screening and keywords — reproducible
     * and cheap, and what a shortlist should be defensible on. The AI reading is a deliberate act a
     * recruiter takes on one candidate, and it already has its own control on the candidate panel.
     * Firing it implicitly for forty-two people also spends forty-two times the tokens for output
     * nobody asked to see.</p>
     */
    @Transactional
    public ShortlistScore calculateScore(Application application, JobPosting posting, boolean withAi) {
        ShortlistScore score = shortlistScoreRepository.findByApplicationId(application.getId())
            .orElse(new ShortlistScore());

        Applicant applicant = hydrate(application.getApplicant());
        // Put the hydrated applicant back on the application, not just into the scoring call.
        // The score is serialised to the client with its application attached, and the shortlist
        // table renders `${applicant.name} ${applicant.surname}` off it — so leaving the stub here
        // showed "null null" for every candidate while the scores beside them were correct.
        // Free: the applicant has already been read on the line above.
        application.setApplicant(applicant);
        ScoreCard card = score(application, applicant, posting);

        score.setApplication(application);
        score.setTotalScore(card.total());
        score.setSkillsMatchScore(card.dimensions().get("skills").score());
        score.setExperienceScore(card.dimensions().get("experience").score());
        score.setEducationScore(card.dimensions().get("education").score());
        score.setScreeningScore(card.dimensions().get("screening").score());
        score.setKeywordMatchScore(card.dimensions().get("keywords").score());

        try {
            score.setScoreBreakdown(objectMapper.writeValueAsString(card.toBreakdown()));
        } catch (Exception e) {
            logger.warn("Failed to serialize score breakdown: {}", e.getMessage());
        }

        if (withAi) {
            enrichWithAi(score, application, posting);
        }

        return shortlistScoreRepository.save(score);
    }

    /**
     * Loads the full applicant behind an association that is only ever an id.
     *
     * <p>{@code DynamoApplicationRepository.toEntity} rebuilds {@code application.getApplicant()} as
     * a <b>stub carrying the id and nothing else</b>. Every other field — skills, experience,
     * education — comes back null, and null is indistinguishable from "this candidate listed
     * nothing". Scoring therefore marked skills, experience and education unscorable for every
     * single applicant, which is three of the five dimensions and 75% of the weight. What survived
     * was the keyword dimension, because it reads the application's own text rather than the
     * applicant record.</p>
     *
     * <p>The visible symptom was a shortlist that shortlisted nobody: on the Senior Investment
     * Analyst vacancy, six candidates whose records literally list "Investment analysis" and
     * "Financial modelling" — both named in the vacancy's required skills — topped out at 3.7 out
     * of 100. No threshold a recruiter would choose could ever select anyone.</p>
     *
     * <p>This is the same defect class as {@code DynamoOfferRepository.toEntity}, which likewise
     * returned an unhydrated association and produced "Unknown Candidate" on the offers screen. A
     * stubbed association is the recurring shape of bug in this repository, and the lesson is that
     * an association loaded from Dynamo must be treated as an id until proven otherwise.</p>
     */
    private Applicant hydrate(Applicant stub) {
        if (stub == null || stub.getId() == null) return stub;
        // Fall back to the stub rather than null: a missing applicant record should degrade the
        // score to "could not assess", not throw away the application entirely.
        return applicantRepository.findById(stub.getId()).orElse(stub);
    }

    /**
     * Hydrates the applicant behind every score in a list, so the rows a client renders carry
     * named candidates rather than stubs.
     *
     * <p>Needed on the paths that hand back scores read straight from
     * {@code shortlistScoreRepository}: those applications are rebuilt by
     * {@code DynamoApplicationRepository.toEntity} and carry the id-only applicant stub, so the
     * per-application hydration done during scoring does not reach them.</p>
     *
     * <p>Batched by distinct applicant id rather than resolved per row. Forty-two applications
     * from a dozen repeat candidates is a dozen reads, not forty-two, and this runs on a screen
     * that already renders slowly. Applicants that are already hydrated are skipped entirely, so
     * a list that needs nothing costs no reads at all.</p>
     */
    private void hydrateApplicants(List<ShortlistScore> scores) {
        if (scores == null || scores.isEmpty()) return;

        Set<String> needed = scores.stream()
            .map(ShortlistScore::getApplication)
            .filter(Objects::nonNull)
            .map(Application::getApplicant)
            .filter(a -> a != null && a.getId() != null && a.getName() == null)
            .map(Applicant::getId)
            .collect(Collectors.toSet());
        if (needed.isEmpty()) return;

        Map<String, Applicant> loaded = new HashMap<>();
        for (String id : needed) {
            applicantRepository.findById(id).ifPresent(a -> loaded.put(a.getId(), a));
        }

        for (ShortlistScore score : scores) {
            Application application = score.getApplication();
            if (application == null || application.getApplicant() == null) continue;
            Applicant full = loaded.get(application.getApplicant().getId());
            if (full != null) {
                application.setApplicant(full);
            }
        }
    }

    /** Pure assembly of the five dimensions — no persistence, so it can be reasoned about. */
    private ScoreCard score(Application application, Applicant applicant, JobPosting posting) {
        if (posting == null) {
            logger.warn("Application {} has no job posting — only the recruiter rating can be scored",
                application.getId());
        }

        Dimension skills = CandidateScoring.skills(
            applicant == null ? null : CandidateScoring.parseSkills(applicant.getSkills()),
            posting == null ? null : posting.getRequiredSkills(),
            posting == null ? null : posting.getPreferredSkills());

        Dimension experience = CandidateScoring.experience(
            applicant == null ? null : CandidateScoring.parseExperienceYears(applicant.getExperience()),
            posting == null ? 0 : posting.getMinExperienceYears());

        Dimension education = CandidateScoring.education(
            applicant == null ? null : CandidateScoring.parseHighestEducation(applicant.getEducation()),
            posting == null ? null : posting.getMinEducationLevel());

        Dimension screening = CandidateScoring.screening(application.getRating());

        Dimension keywords = CandidateScoring.keywords(
            candidateText(application, applicant),
            posting == null ? null : posting.getRequirements());

        return ScoreCard.of(skills, experience, education, screening, keywords);
    }

    /**
     * Adds the model's reading of the CV, where there is a model and a CV.
     *
     * <p><b>The deterministic score is never overwritten.</b> The AI contributes a written
     * assessment and its own view of matched and missing skills, which a recruiter can read and
     * disagree with; the number that decides the shortlist stays the one computed from the
     * vacancy's stated requirements. For a public entity a shortlist has to be defensible, and
     * "the model said so" is not a defence.</p>
     *
     * <p>Silently skipped when AI is disabled, no provider is wired, or the candidate has no
     * readable CV — all of which are the normal state today. A screening failure must never cost
     * a candidate their deterministic score.</p>
     */
    private void enrichWithAi(ShortlistScore score, Application application, JobPosting posting) {
        if (cvScreeningAiService == null || aiService == null || !aiService.isEnabled()) {
            return;
        }
        Applicant applicant = application.getApplicant();
        if (applicant == null || posting == null) return;

        String cv = cvText(applicant.getId());
        if (cv.isBlank()) return;   // nothing to screen — see CvUploadController

        List<String> requirements = new ArrayList<>();
        if (posting.getRequiredSkills() != null) requirements.addAll(posting.getRequiredSkills());
        if (posting.getRequirements() != null && !posting.getRequirements().isBlank()) {
            requirements.add(posting.getRequirements());
        }
        if (requirements.isEmpty()) return;

        try {
            // The AI service records usage against a user id for audit and cost attribution.
            // A scoring run is the system acting on a vacancy, not a person clicking, so it is
            // attributed to SYSTEM rather than to whoever happened to trigger the recalculation.
            CvScreeningResult result = cvScreeningAiService.screenCandidate(
                "SYSTEM", application.getId(), requirements,
                application.getCandidateName(), cv);

            score.setAiSummary(result.getSummary());
            score.setAiMatchedSkills(objectMapper.writeValueAsString(result.getMatchedSkills()));
            score.setAiMissingSkills(objectMapper.writeValueAsString(result.getMissingSkills()));
        } catch (Exception e) {
            logger.warn("AI screening failed for application {} — the deterministic score stands: {}",
                application.getId(), e.getMessage());
        }
    }

    /**
     * Everything the candidate wrote or had recorded, for the keyword sweep.
     *
     * <p>Includes the text of any uploaded CV. That is the point of extracting it at upload: a
     * candidate's actual document usually says far more than the handful of structured fields a
     * recruiter had time to capture, and before CV storage existed this method had only those
     * fields to work with.</p>
     */
    private String candidateText(Application application, Applicant applicant) {
        StringBuilder sb = new StringBuilder();
        if (application.getCoverLetter() != null) sb.append(application.getCoverLetter()).append(' ');
        if (applicant != null) {
            if (applicant.getSkills() != null) sb.append(applicant.getSkills()).append(' ');
            if (applicant.getExperience() != null) sb.append(applicant.getExperience()).append(' ');
            if (applicant.getEducation() != null) sb.append(applicant.getEducation()).append(' ');
            sb.append(cvText(applicant.getId()));
        }
        return sb.toString();
    }

    /** Extracted text of the candidate's most recent readable CV, or empty. */
    private String cvText(String applicantId) {
        if (applicantId == null) return "";
        try {
            return documentRepository.findCvDocumentsByApplicant(applicantId).stream()
                .map(Document::getExtractedText)
                .filter(t -> t != null && !t.isBlank())
                .findFirst()
                .orElse("");
        } catch (Exception e) {
            // A CV that cannot be loaded must not stop the candidate being scored on everything else.
            logger.warn("Could not load CV text for applicant {}: {}", applicantId, e.getMessage());
            return "";
        }
    }

    @Transactional
    public List<ShortlistScore> calculateScoresForJobPosting(String jobPostingId) {
        List<Application> applications = applicationRepository.findByJobPostingIdOrderBySubmittedAtDesc(jobPostingId);
        // One posting read for the whole vacancy rather than one per application.
        JobPosting posting = jobPostingRepository.findById(jobPostingId).orElse(null);
        // Deliberately without the AI pass — see calculateScore(.., withAi). A recruiter screens
        // an individual candidate from the candidate panel; scoring a vacancy must not silently
        // become one model call per applicant.
        return applications.stream()
            .map(app -> calculateScore(app, posting, false))
            .toList();
    }

    @Transactional
    public List<ShortlistScore> autoShortlist(String jobPostingId, double threshold, String userId) {
        calculateScoresForJobPosting(jobPostingId);

        List<ShortlistScore> scores = shortlistScoreRepository.findByJobPostingIdOrderByScore(jobPostingId);
        int advanced = 0;
        boolean runnerIsHiringManagerOrAdmin = actsAsHiringManagerOrAdmin(userId);
        for (ShortlistScore score : scores) {
            boolean shortlisted = score.getTotalScore() >= threshold;
            score.setIsShortlisted(shortlisted);
            applyApprovalRule(score, shortlisted, userId, runnerIsHiringManagerOrAdmin);

            if (shortlisted) {
                // Load the real application. The one hanging off the score is a stub carrying ids
                // and nothing else, so reading a status off it yields null — which is neither
                // SUBMITTED nor an error, so every candidate would silently fail to advance. And
                // mutating that stub wrote the new status to an object nobody persists: the loop
                // saved the ShortlistScore and never the Application at all.
                Application application = score.getApplication() == null ? null
                    : applicationRepository.findById(score.getApplication().getId()).orElse(null);

                if (application == null) {
                    logger.warn("Shortlisted score {} has no resolvable application — flag set, "
                        + "candidate not advanced", score.getId());
                } else if (application.getStatus() == ApplicationStatus.SUBMITTED) {
                    application.setStatus(ApplicationStatus.SCREENING);
                    applicationRepository.save(application);   // the change has to outlive the loop
                    notificationService.notifyApplicationShortlisted(application);
                    if (talentPoolRetentionService != null && application.getApplicant() != null) {
                        talentPoolRetentionService.recordEngagement(
                                application.getApplicant().getId(), "shortlisted");
                    }
                    advanced++;
                }
                // Keep the association whole on the way back out — see the note in
                // DynamoShortlistScoreRepository.toEntity. Saving with a null application is what
                // erased applicationId on six rows.
                if (application != null) {
                    score.setApplication(application);
                }
            }
            shortlistScoreRepository.save(score);
        }

        long shortlisted = scores.stream().filter(ShortlistScore::getIsShortlisted).count();

        // Auto-shortlisting moves candidates through the pipeline and emails them. An action with
        // that reach on a public entity's recruitment must be answerable eighteen months later:
        // who ran it, against which vacancy, at what threshold, and how many it moved.
        auditLogService.logUserAction(userId, "SHORTLIST_AUTO_RUN", "JOB_POSTING", jobPostingId,
            String.format("Auto-shortlist on posting %s at threshold %.0f: %d of %d shortlisted, "
                    + "%d advanced to screening",
                jobPostingId, threshold, shortlisted, scores.size(), advanced));

        logger.info("Auto-shortlisted for job posting {} with threshold {}: {} shortlisted out of {}",
            jobPostingId, threshold, shortlisted, scores.size());

        // These scores came back from the repository, so their applications carry the id-only
        // applicant stub regardless of what scoring hydrated. Name them before they go out.
        hydrateApplicants(scores);

        return scores;
    }

    @Transactional
    public ShortlistScore overrideShortlistDecision(String scoreId, boolean include, String reason, String userId) {
        ShortlistScore score = shortlistScoreRepository.findById(scoreId)
            .orElseThrow(() -> new RuntimeException("Score not found: " + scoreId));

        // score.getApplication() is only ever an id-stub on this read path (see hydrateApplicants
        // below) — re-fetched here rather than trusted directly, the same precaution every other
        // service in this codebase takes around this exact relation.
        if (score.getApplication() != null && score.getApplication().getId() != null) {
            applicationRepository.findById(score.getApplication().getId())
                    .ifPresent(application -> applicationLifecycleGuard.requireNotTerminal(application, "shortlist"));
        }

        boolean wasShortlisted = Boolean.TRUE.equals(score.getIsShortlisted());
        score.setIsShortlisted(include);
        score.setManuallyOverridden(true);
        score.setOverrideReason(reason);
        applyApprovalRule(score, include, userId);

        String candidate = score.getApplication() != null && score.getApplication().getCandidateName() != null
            ? score.getApplication().getCandidateName() : "candidate " + scoreId;

        // The single most consequential action in shortlisting: a person overruling the model
        // about someone's application. Recording the direction and the stated reason is what
        // makes the decision defensible rather than merely made.
        auditLogService.logUserAction(userId, "SHORTLIST_OVERRIDDEN", "SHORTLIST_SCORE", scoreId,
            String.format("%s %s the shortlist (was %s, score %.1f). Reason: %s",
                candidate,
                include ? "included in" : "excluded from",
                wasShortlisted ? "included" : "excluded",
                score.getTotalScore() == null ? 0.0 : score.getTotalScore(),
                reason == null || reason.isBlank() ? "not stated" : reason));

        logger.info("Manual override on score {}: {} by user {}", scoreId, include ? "included" : "excluded", userId);
        ShortlistScore saved = shortlistScoreRepository.save(score);
        // The overridden row is rendered straight back into the table, so it needs a name for the
        // same reason the list paths do.
        hydrateApplicants(List.of(saved));
        return saved;
    }

    /**
     * The Hiring Manager's own sign-off on a shortlist, separate from {@link #overrideShortlistDecision}:
     * that method is "include or exclude this candidate", this one is "I have reviewed someone
     * else's shortlist call". Gated to HIRING_MANAGER/ADMIN at the controller
     * ({@code @PreAuthorize}), not re-checked here.
     *
     * <p>A rejection also clears {@code isShortlisted} rather than leaving two facts — approved
     * false, shortlisted true — for a Recruiter to notice and reconcile later. If they still think
     * the candidate belongs on the shortlist, that is a fresh decision through
     * {@link #overrideShortlistDecision}, which lands back at {@code PENDING_APPROVAL} for another
     * look.
     */
    @Transactional
    public ShortlistScore recordHiringManagerApproval(String scoreId, boolean approved, String reason, String userId) {
        ShortlistScore score = shortlistScoreRepository.findById(scoreId)
            .orElseThrow(() -> new RuntimeException("Score not found: " + scoreId));

        if (score.getApplication() != null && score.getApplication().getId() != null) {
            applicationRepository.findById(score.getApplication().getId())
                    .ifPresent(application -> applicationLifecycleGuard.requireNotTerminal(application, "approve a shortlist"));
        }

        score.setApprovalStatus(approved ? ShortlistApprovalStatus.APPROVED : ShortlistApprovalStatus.REJECTED);
        score.setApprovedBy(userId);
        score.setApprovedAt(LocalDateTime.now());
        if (!approved) {
            score.setIsShortlisted(false);
        }

        String candidate = score.getApplication() != null && score.getApplication().getCandidateName() != null
            ? score.getApplication().getCandidateName() : "candidate " + scoreId;

        auditLogService.logUserAction(userId, approved ? "SHORTLIST_APPROVED" : "SHORTLIST_REJECTED",
            "SHORTLIST_SCORE", scoreId,
            String.format("%s's shortlist %s by the Hiring Manager. Reason: %s",
                candidate,
                approved ? "approved" : "rejected and removed from the shortlist",
                reason == null || reason.isBlank() ? "not stated" : reason));

        logger.info("Hiring Manager {} on score {}: {}", approved ? "approval" : "rejection", scoreId, userId);
        ShortlistScore saved = shortlistScoreRepository.save(score);

        // Back to whoever made the original call — null whenever the Hiring Manager self-approved
        // their own shortlist, since there is nobody else to tell.
        if (score.getRequestedBy() != null) {
            String jobTitle = jobTitleFor(score.getApplication());
            if (approved) {
                notificationService.notifyShortlistApproved(score.getRequestedBy(), candidate, jobTitle);
            } else {
                notificationService.notifyShortlistRejected(score.getRequestedBy(), candidate, jobTitle, reason);
            }
        }

        hydrateApplicants(List.of(saved));
        return saved;
    }

    /** Whether, and how, a shortlisted score becomes effective immediately rather than needing
     *  Hiring Manager sign-off first — see {@link ShortlistApprovalStatus}. Excluding a candidate
     *  clears any prior approval state rather than leaving a stale one behind. */
    private void applyApprovalRule(ShortlistScore score, boolean shortlisted, String userId) {
        applyApprovalRule(score, shortlisted, userId, actsAsHiringManagerOrAdmin(userId));
    }

    private void applyApprovalRule(ShortlistScore score, boolean shortlisted, String userId,
                                    boolean actorIsHiringManagerOrAdmin) {
        if (!shortlisted) {
            score.setApprovalStatus(null);
            score.setApprovedBy(null);
            score.setApprovedAt(null);
            score.setRequestedBy(null);
            return;
        }
        if (actorIsHiringManagerOrAdmin) {
            score.setApprovalStatus(ShortlistApprovalStatus.APPROVED);
            score.setApprovedBy(userId);
            score.setApprovedAt(LocalDateTime.now());
            score.setRequestedBy(null);
        } else {
            score.setApprovalStatus(ShortlistApprovalStatus.PENDING_APPROVAL);
            score.setApprovedBy(null);
            score.setApprovedAt(null);
            score.setRequestedBy(userId);
            notifyHiringManagerApprovalNeeded(score);
        }
    }

    private boolean actsAsHiringManagerOrAdmin(String userId) {
        return userRepository.findById(userId)
            .map(u -> u.getRole() == User.Role.HIRING_MANAGER || u.getRole() == User.Role.ADMIN)
            .orElse(false);
    }

    /**
     * Tells the Hiring Manager who owns this candidacy's requisition that a shortlist needs their
     * sign-off. Silently does nothing if the posting has no linked requisition or the requisition
     * has no assigned Hiring Manager yet — nobody to notify is the honest outcome there, not a
     * fault to raise an exception over and block the shortlist decision on.
     */
    private void notifyHiringManagerApprovalNeeded(ShortlistScore score) {
        Application application = score.getApplication();
        if (application == null || application.getJobPostingId() == null) return;
        JobPosting posting = jobPostingRepository.findById(application.getJobPostingId()).orElse(null);
        if (posting == null || posting.getRequisitionId() == null) return;
        Requisition requisition = requisitionRepository.findById(posting.getRequisitionId()).orElse(null);
        if (requisition == null || requisition.getHiringManagerId() == null) return;

        String candidate = application.getCandidateName() != null ? application.getCandidateName() : "A candidate";
        notificationService.notifyShortlistApprovalRequired(
                requisition.getHiringManagerId(), candidate, posting.getTitle());
    }

    /** The application's own stub already carries {@code jobPostingId} (see
     *  {@code DynamoShortlistScoreRepository.toEntity}), so this is a lookup, not a second fetch
     *  of the application itself. */
    private String jobTitleFor(Application application) {
        if (application == null || application.getJobPostingId() == null) return "the role";
        return jobPostingRepository.findById(application.getJobPostingId())
                .map(JobPosting::getTitle)
                .orElse("the role");
    }

    /**
     * The stored shortlist state for one application, so a control can show what is true rather
     * than what was last clicked.
     *
     * <p>Deliberately does not score on a read. A GET that creates a row would mean merely opening
     * a candidate's record wrote a scoring decision against them; {@code scored: false} is the
     * honest answer for a vacancy nobody has scored yet.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> getShortlistStateForApplication(String applicationId) {
        return shortlistScoreRepository.findByApplicationId(applicationId)
            .map(score -> {
                Map<String, Object> state = new LinkedHashMap<>();
                state.put("scored", true);
                state.put("shortlisted", Boolean.TRUE.equals(score.getIsShortlisted()));
                state.put("manuallyOverridden", Boolean.TRUE.equals(score.getManuallyOverridden()));
                state.put("totalScore", score.getTotalScore() == null ? 0.0 : score.getTotalScore());
                state.put("approvalStatus", score.getApprovalStatus() == null ? null : score.getApprovalStatus().name());
                return state;
            })
            .orElseGet(() -> {
                Map<String, Object> state = new LinkedHashMap<>();
                state.put("scored", false);
                state.put("shortlisted", false);
                return state;
            });
    }

    /**
     * Shortlist state for many applications, keyed by application id.
     *
     * <p>An application with no score row is simply absent from the result rather than reported as
     * {@code false}: "nobody has scored this vacancy" and "this candidate was considered and left
     * off" are different facts, and the caller should be able to tell them apart.
     */
    @Transactional(readOnly = true)
    public Map<String, Boolean> getShortlistStatesForApplications(List<String> applicationIds) {
        Map<String, Boolean> states = new LinkedHashMap<>();
        if (applicationIds == null) return states;

        for (String applicationId : applicationIds) {
            shortlistScoreRepository.findByApplicationId(applicationId).ifPresent(score ->
                states.put(applicationId, Boolean.TRUE.equals(score.getIsShortlisted())));
        }
        return states;
    }

    /**
     * Include or exclude one application from the shortlist, identified by the application itself.
     *
     * <p>{@link #overrideShortlistDecision} keys on a score id, which only exists once someone has
     * run scoring for the whole vacancy. That made a per-candidate shortlist action impossible to
     * offer anywhere a candidate appears — the caller would have to know whether a score row
     * happened to exist, and do something else if it did not. Here the score is computed on demand
     * when it is missing, so the decision is always recorded against a real assessment rather than
     * an empty row, and every surface can offer a single unconditional action.
     *
     * <p>Scoring runs without the AI pass: this is a person making the call, and a deterministic
     * score computed in milliseconds is the right thing to attach to their decision. Waiting
     * twenty seconds for a model to also have an opinion would make a quick action not one.
     */
    @Transactional
    public ShortlistScore setShortlistedForApplication(String applicationId, boolean include,
                                                       String reason, String userId) {
        // Register #126: removal has to say why; inclusion does not.
        //
        // The reason is stored as `overrideReason` — the same field the panel-override screen fills
        // from a required textarea and the audit trail reads back as somebody's stated reason. The
        // candidate-record button used to send the literal 'Removed from the shortlist' instead, so
        // the identical decision was recorded honestly or fabricated depending only on which screen
        // it was taken from. Only exclusion is checked: adding a candidate is reversible and its
        // reason is a true description of where the click happened, not a stand-in for a judgement.
        if (!include && (reason == null || reason.isBlank())) {
            throw new IllegalArgumentException(
                    "A reason is required to remove a candidate from the shortlist.");
        }

        ShortlistScore score = shortlistScoreRepository.findByApplicationId(applicationId).orElse(null);

        if (score == null) {
            Application application = applicationRepository.findById(applicationId)
                .orElseThrow(() -> new RuntimeException("Application not found: " + applicationId));
            JobPosting posting = application.getJobPostingId() == null ? null
                : jobPostingRepository.findById(application.getJobPostingId()).orElse(null);
            score = calculateScore(application, posting, false);
        }

        return overrideShortlistDecision(score.getId(), include, reason, userId);
    }

    public Map<String, Object> getShortlistingSummary(String jobPostingId) {
        List<ShortlistScore> scores = shortlistScoreRepository.findByJobPostingIdOrderByScore(jobPostingId);
        JobPosting posting = jobPostingRepository.findById(jobPostingId).orElse(null);

        long shortlisted = scores.stream().filter(ShortlistScore::getIsShortlisted).count();
        double avgScore = scores.stream().mapToDouble(ShortlistScore::getTotalScore).average().orElse(0);

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalCandidates", scores.size());
        summary.put("shortlisted", shortlisted);
        summary.put("notShortlisted", scores.size() - shortlisted);
        summary.put("averageScore", Math.round(avgScore * 100.0) / 100.0);
        summary.put("highestScore", scores.stream().mapToDouble(ShortlistScore::getTotalScore).max().orElse(0));
        summary.put("lowestScore", scores.stream().mapToDouble(ShortlistScore::getTotalScore).min().orElse(0));

        // Which dimensions this vacancy can be scored on at all.
        //
        // Requirements are only editable while a posting is DRAFT or REJECTED, and shortlisting
        // only appears from APPROVED onward — so a vacancy approved without structured
        // requirements can never acquire them. Without this the panel would show skills as
        // unscorable for every candidate with no way to tell that the gap is in the VACANCY,
        // not in the applicants.
        List<String> notConfigured = new ArrayList<>();
        if (posting == null) {
            notConfigured.add("job posting not found");
        } else {
            if (posting.getRequiredSkills() == null || posting.getRequiredSkills().isEmpty()) {
                notConfigured.add("required skills");
            }
            if (posting.getMinEducationLevel() == null) {
                notConfigured.add("minimum qualification");
            }
            if (posting.getRequirements() == null || posting.getRequirements().isBlank()) {
                notConfigured.add("requirements text");
            }
        }
        summary.put("vacancyGaps", notConfigured);
        summary.put("vacancyFullyConfigured", notConfigured.isEmpty());

        return summary;
    }

    /**
     * Every shortlisted candidate across every requisition this Hiring Manager owns — the
     * cross-requisition view the Hiring Manager dashboard shows, as opposed to
     * {@link #getShortlistingSummary} and the rest of this class, which are all scoped to one
     * job posting at a time.
     *
     * <p>Two tenant-scoped queries (requisitions, then their postings), each followed by an
     * in-memory filter — see {@code RequisitionDataRepository#findByHiringManagerId} and
     * {@code JobPostingDataRepository#findByRequisitionIdIn} for why: neither
     * {@code hiringManagerId} nor {@code requisitionId} has a dedicated index. Fine at today's
     * scale; a real GSI is the next step if this becomes a hot path.
     */
    @Transactional(readOnly = true)
    public List<ShortlistScore> getMyShortlistedCandidates(String hiringManagerId) {
        List<String> requisitionIds = requisitionRepository.findByHiringManagerId(hiringManagerId).stream()
                .map(Requisition::getId)
                .toList();
        if (requisitionIds.isEmpty()) return List.of();

        List<String> jobPostingIds = jobPostingRepository.findByRequisitionIdIn(requisitionIds).stream()
                .map(JobPosting::getId)
                .toList();
        if (jobPostingIds.isEmpty()) return List.of();

        List<ShortlistScore> shortlisted = jobPostingIds.stream()
                .flatMap(id -> shortlistScoreRepository.findByJobPostingIdOrderByScore(id).stream())
                .filter(s -> Boolean.TRUE.equals(s.getIsShortlisted()))
                .collect(Collectors.toList());

        hydrateApplicants(shortlisted);
        return shortlisted;
    }

}
