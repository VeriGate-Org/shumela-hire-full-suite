package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.NotificationPriority;
import com.arthmatic.shumelahire.entity.NotificationType;
import com.arthmatic.shumelahire.entity.ReferenceCheck;
import com.arthmatic.shumelahire.entity.ReferenceCheckCompletionMethod;
import com.arthmatic.shumelahire.entity.ReferenceCheckResponse;
import com.arthmatic.shumelahire.entity.ReferenceCheckStatus;
import com.arthmatic.shumelahire.entity.ReferenceCheckTemplate;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.config.tenant.TenantContext;
import com.arthmatic.shumelahire.entity.Tenant;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.ReferenceCheckDataRepository;
import com.arthmatic.shumelahire.repository.ReferenceCheckTemplateDataRepository;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.repository.TenantDataRepository;
import com.arthmatic.shumelahire.service.email.EmailBrandKit;
import com.arthmatic.shumelahire.service.integration.EmailService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * The in-house reference-check workflow — register #82. IDC does not use DOTS Africa's
 * {@code REFERENCE_CHECK} type at all (confirmed 21 Dec 2026), so this is the only
 * reference-check mechanism on this contract, not an alternative alongside one.
 * <p>
 * Two ways to fill in a {@link ReferenceCheck}, one shared completion path ({@link #complete}) so
 * they can never produce differently-shaped data: the referee themselves via an unauthenticated
 * single-use token link ({@link #submitSelfServiceResponses}), or a staff member live during a
 * phone call ({@link #submitPhoneResponses}).
 * <p>
 * Also owns the pipeline-gate enforcement ({@link #enforceReferenceCheckCompletion}) that
 * {@code ApplicationLifecycleGuard} calls alongside the existing, independent DOTS-mediated
 * background-check gate.
 */
@Service
@Transactional
public class ReferenceCheckService {

    private static final Logger logger = LoggerFactory.getLogger(ReferenceCheckService.class);
    private static final String ENTITY_TYPE = "REFERENCE_CHECK";
    private static final int TOKEN_BYTES = 32;
    private static final long TOKEN_VALIDITY_DAYS = 14;
    private static final int DEFAULT_REQUIRED_REFERENCE_CHECK_COUNT = 2;

    private final SecureRandom secureRandom = new SecureRandom();

    @Autowired
    private ReferenceCheckDataRepository referenceCheckRepository;

    @Autowired
    private ReferenceCheckTemplateDataRepository referenceCheckTemplateRepository;

    @Autowired
    private ApplicationDataRepository applicationRepository;

    @Autowired
    private ApplicantDataRepository applicantRepository;

    @Autowired
    private ApplicationJobPostingResolver jobPostingResolver;

    @Autowired
    private RequisitionDataRepository requisitionRepository;

    @Autowired
    private EmailService emailService;

    @Autowired
    private AuditLogService auditLogService;

    @Autowired
    private TenantDataRepository tenantRepository;

    @Autowired
    private NotificationService notificationService;

    @Value("${APP_URL:}")
    private String appUrl;

    @Value("${shumelahire.reference-check.reminder-window-days:5}")
    private int reminderWindowDays;

    /**
     * Creates a reference check and emails the referee's self-service link in one action — the
     * staff-facing "request a reference check" button does not expose a separate send step.
     * <p>
     * Stays at {@code PENDING_SEND} if the email genuinely fails to go out (not caught and
     * swallowed): unlike {@code ConsentRequestService}'s e-signature flow, where the provider
     * emails the signer independently of anything we do, this send IS the delivery mechanism —
     * a referee who never receives the link has no other path to it, so staff need to see the
     * failure, not a false "sent."
     */
    public ReferenceCheck requestAndSend(String applicationId, String refereeName, String refereeEmail,
                                          String refereePhone, String relationshipToApplicant,
                                          String requestedBy) {
        Application application = applicationRepository.findById(applicationId)
                .orElseThrow(() -> new RuntimeException("Application not found: " + applicationId));

        ReferenceCheck referenceCheck = new ReferenceCheck();
        referenceCheck.setApplication(application);
        referenceCheck.setRefereeName(refereeName);
        referenceCheck.setRefereeEmail(refereeEmail);
        referenceCheck.setRefereePhone(refereePhone);
        referenceCheck.setRelationshipToApplicant(relationshipToApplicant);
        referenceCheck.setStatus(ReferenceCheckStatus.PENDING_SEND);
        referenceCheck.setRequestedBy(requestedBy);
        referenceCheck.setAccessToken(generateToken());
        referenceCheck.setTokenExpiresAt(LocalDateTime.now().plusDays(TOKEN_VALIDITY_DAYS));

        ReferenceCheck saved = referenceCheckRepository.save(referenceCheck);

        auditLogService.saveLog(requestedBy, "REFERENCE_CHECK_REQUESTED", ENTITY_TYPE, saved.getId(),
                String.format("Reference check requested for application %s (referee: %s)",
                        applicationId, refereeEmail));

        boolean sent = sendSelfServiceEmail(saved, application);
        if (sent) {
            saved.setStatus(ReferenceCheckStatus.SENT);
            saved.setSentAt(LocalDateTime.now());
            saved.onUpdate();
            saved = referenceCheckRepository.save(saved);
            auditLogService.saveLog(requestedBy, "REFERENCE_CHECK_SENT", ENTITY_TYPE, saved.getId(),
                    String.format("Reference check %s emailed to %s", saved.getId(), refereeEmail));
        } else {
            auditLogService.saveLog(requestedBy, "REFERENCE_CHECK_SEND_FAILED", ENTITY_TYPE, saved.getId(),
                    String.format("Failed to email reference check %s to %s — remains Pending Send",
                            saved.getId(), refereeEmail));
            logger.warn("Reference check {} created but email to {} failed — left at PENDING_SEND",
                    saved.getId(), refereeEmail);
        }

        return saved;
    }

    /**
     * Resolves a token to its reference check, applying the same "is it still usable" rule the
     * controller needs before rendering the public form. Returns empty uniformly for not-found,
     * expired, and already-completed — the public endpoint 404s on all three rather than leaking
     * which one applied.
     */
    @Transactional(readOnly = true)
    public Optional<ReferenceCheck> findUsableByToken(String token) {
        return referenceCheckRepository.findByAccessToken(token)
                .filter(rc -> rc.getStatus() != ReferenceCheckStatus.COMPLETED
                        && rc.getStatus() != ReferenceCheckStatus.EXPIRED)
                .filter(rc -> rc.getTokenExpiresAt() == null
                        || rc.getTokenExpiresAt().isAfter(LocalDateTime.now()));
    }

    /**
     * The candidate name and job title to show the referee. {@code ReferenceCheck.getApplication()}
     * (and, one level further, {@code Application.getApplicant()}) only ever carries an {@code id}
     * — neither {@code DynamoReferenceCheckRepository} nor {@code DynamoApplicationRepository}
     * hydrates the referenced record — so this fetches both explicitly rather than trusting the
     * nested object graph. Falls back to generic text rather than failing the page.
     */
    @Transactional(readOnly = true)
    public ReferenceCheckDisplayInfo resolveDisplayInfo(ReferenceCheck referenceCheck) {
        String applicationId = referenceCheck.getApplication() != null
                ? referenceCheck.getApplication().getId() : null;
        Application application = applicationId != null
                ? applicationRepository.findById(applicationId).orElse(null) : null;

        String jobTitle = application != null && application.getJobTitle() != null
                ? application.getJobTitle() : "";

        return new ReferenceCheckDisplayInfo(resolveCandidateName(application), jobTitle);
    }

    public record ReferenceCheckDisplayInfo(String candidateName, String jobTitle) {
    }

    /**
     * The real candidate name for a given {@code Application} — {@code Application.getApplicant()}
     * only ever carries an {@code id} ({@code DynamoApplicationRepository} never hydrates it), so
     * this fetches the real {@code Applicant} explicitly rather than calling
     * {@code getApplicant().getFullName()} straight off the shallow object, which is blank for
     * every applicant regardless of what their real record says. Used both for the display the
     * referee sees and for every outbound email naming the candidate.
     */
    private String resolveCandidateName(Application application) {
        String applicantId = application != null && application.getApplicant() != null
                ? application.getApplicant().getId() : null;
        if (applicantId == null) {
            return "the candidate";
        }
        return applicantRepository.findById(applicantId)
                .map(Applicant::getFullName)
                .filter(name -> name != null && !name.isBlank())
                .orElse("the candidate");
    }

    /** The questions to render for a usable token — the tenant's current template, not whatever
     *  was snapshotted onto a previous completed record (there is none yet, by definition). */
    @Transactional(readOnly = true)
    public List<String> currentQuestions() {
        return referenceCheckTemplateRepository.findActive()
                .map(ReferenceCheckTemplate::getQuestions)
                .filter(q -> q != null && !q.isEmpty())
                .orElseGet(ReferenceCheckTemplate::defaultQuestions);
    }

    /**
     * Replaces the tenant's active question template — the write path {@code save()} always had
     * but nothing ever called, leaving every tenant on {@link ReferenceCheckTemplate#defaultQuestions()}
     * with no way to change it. Blank entries are dropped and the rest trimmed rather than rejected
     * outright, since a staff member editing a list in a browser will routinely leave one row empty.
     * Already-answered records are unaffected — {@link ReferenceCheckResponse} snapshots question
     * text at completion time, so this only changes what the *next* reference check asks.
     */
    public List<String> updateQuestions(List<String> questions, String updatedByUserId) {
        List<String> cleaned = questions == null ? List.of() : questions.stream()
                .map(q -> q == null ? "" : q.trim())
                .filter(q -> !q.isBlank())
                .collect(Collectors.toList());
        if (cleaned.isEmpty()) {
            throw new IllegalArgumentException("At least one question is required");
        }

        ReferenceCheckTemplate template = new ReferenceCheckTemplate();
        template.setQuestions(cleaned);
        template.setUpdatedByUserId(updatedByUserId);
        template.setUpdatedAt(LocalDateTime.now());
        ReferenceCheckTemplate saved = referenceCheckTemplateRepository.save(template);

        auditLogService.saveLog(updatedByUserId, "REFERENCE_CHECK_TEMPLATE_UPDATED",
                "REFERENCE_CHECK_TEMPLATE", saved.getId(),
                String.format("Reference-check question set updated to %d question(s)", cleaned.size()));

        return saved.getQuestions();
    }

    /** The referee's own submission via the public link. */
    public ReferenceCheck submitSelfServiceResponses(String token, List<String> answers) {
        ReferenceCheck referenceCheck = findUsableByToken(token)
                .orElseThrow(() -> new IllegalStateException("This reference check link is no longer valid."));
        return complete(referenceCheck, answers, ReferenceCheckCompletionMethod.SELF_SERVICE, null);
    }

    /** A staff member filling in the same fields live during a phone call. */
    public ReferenceCheck submitPhoneResponses(String id, List<String> answers, String staffUserId) {
        ReferenceCheck referenceCheck = referenceCheckRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Reference check not found: " + id));
        if (referenceCheck.getStatus() == ReferenceCheckStatus.COMPLETED) {
            throw new IllegalStateException("Reference check " + id + " is already completed.");
        }
        return complete(referenceCheck, answers, ReferenceCheckCompletionMethod.PHONE, staffUserId);
    }

    /**
     * The one place either submission path actually writes responses — so a self-service
     * completion and a phone completion can never end up differently shaped.
     */
    private ReferenceCheck complete(ReferenceCheck referenceCheck, List<String> answers,
                                     ReferenceCheckCompletionMethod method, String staffUserId) {
        List<String> questions = currentQuestions();
        List<ReferenceCheckResponse> responses = new ArrayList<>();
        for (int i = 0; i < questions.size(); i++) {
            String answer = (answers != null && i < answers.size()) ? answers.get(i) : null;
            responses.add(new ReferenceCheckResponse("q" + (i + 1), questions.get(i), answer));
        }

        referenceCheck.setResponses(responses);
        referenceCheck.setCompletionMethod(method);
        referenceCheck.setCompletedByUserId(method == ReferenceCheckCompletionMethod.PHONE ? staffUserId : null);
        referenceCheck.setStatus(ReferenceCheckStatus.COMPLETED);
        referenceCheck.setCompletedAt(LocalDateTime.now());
        referenceCheck.onUpdate();

        ReferenceCheck saved = referenceCheckRepository.save(referenceCheck);

        String actor = method == ReferenceCheckCompletionMethod.PHONE ? staffUserId : "REFEREE";
        auditLogService.saveLog(actor, "REFERENCE_CHECK_COMPLETED", ENTITY_TYPE, saved.getId(),
                String.format("Reference check %s completed via %s", saved.getId(), method));

        return saved;
    }

    @Transactional(readOnly = true)
    public List<ReferenceCheck> getReferenceChecksForApplication(String applicationId) {
        return referenceCheckRepository.findByApplicationIdOrderByCreatedAtDesc(applicationId);
    }

    @Transactional(readOnly = true)
    public List<ReferenceCheck> needsFollowUp(int reminderWindowDays) {
        return referenceCheckRepository.findSentBefore(LocalDateTime.now().minusDays(reminderWindowDays));
    }

    /**
     * Resends the self-service link, once, to referees who have not responded within
     * {@code reminderWindowDays} (default 5) of the original send, and tells the recruiter who
     * requested it either way. Before this, a referee who never clicked the link produced no
     * signal at all — {@link #needsFollowUp} existed as a query but nothing ever called it.
     * <p>
     * Fires once per check via {@code lastReminderSentAt}, the same single-fire shape as
     * {@code RequisitionKpiWarningService}'s warning flag — not a recurring nag, since the referee
     * is a third party outside the organisation, not staff who can be expected to act on repeats.
     * The recruiter notification does fire every sweep the check stays outstanding, since staff
     * chasing by phone (the only remaining path once a reminder has gone out) is exactly the kind
     * of thing a one-time notice is not enough for.
     */
    public void sendOverdueReminders() {
        List<ReferenceCheck> overdue = needsFollowUp(reminderWindowDays);

        int reminded = 0;
        for (ReferenceCheck referenceCheck : overdue) {
            if (referenceCheck.getLastReminderSentAt() == null) {
                remind(referenceCheck);
                reminded++;
            } else {
                notifyRecruiterStillOutstanding(referenceCheck);
            }
        }
        logger.info("Reference-check reminder sweep: {} new reminder(s) sent, {} already-reminded check(s) "
                + "still outstanding, {} total overdue", reminded, overdue.size() - reminded, overdue.size());
    }

    /** First time a check crosses the reminder window: email the referee and notify the recruiter. */
    private void remind(ReferenceCheck referenceCheck) {
        Application application = referenceCheck.getApplication() != null
                ? applicationRepository.findById(referenceCheck.getApplication().getId()).orElse(null)
                : null;
        String candidateName = resolveCandidateName(application);

        boolean sent = sendReminderEmail(referenceCheck, application, candidateName);
        if (sent) {
            referenceCheck.setLastReminderSentAt(LocalDateTime.now());
            referenceCheck.onUpdate();
            referenceCheckRepository.save(referenceCheck);
        }

        auditLogService.saveLog("SYSTEM",
                sent ? "REFERENCE_CHECK_REMINDER_SENT" : "REFERENCE_CHECK_REMINDER_SEND_FAILED",
                ENTITY_TYPE, referenceCheck.getId(),
                String.format("Referee %s has not completed the reference check for %s requested on %s",
                        referenceCheck.getRefereeName(), candidateName, referenceCheck.getSentAt()));

        if (referenceCheck.getRequestedBy() != null) {
            notificationService.sendInternalNotification(referenceCheck.getRequestedBy(),
                    "Reference check awaiting response",
                    String.format("%s hasn't completed the reference check you requested for %s. %s",
                            referenceCheck.getRefereeName(), candidateName,
                            sent ? "A reminder email has been sent."
                                    : "The reminder email failed to send — consider calling them."),
                    NotificationType.REFERENCE_CHECK_NO_RESPONSE, NotificationPriority.MEDIUM);
        }
    }

    /** Still outstanding after its one reminder — staff get told again every sweep, since a repeat
     *  notice to an external referee would not help but a recruiter who still needs to chase does. */
    private void notifyRecruiterStillOutstanding(ReferenceCheck referenceCheck) {
        if (referenceCheck.getRequestedBy() == null) {
            return;
        }
        Application application = referenceCheck.getApplication() != null
                ? applicationRepository.findById(referenceCheck.getApplication().getId()).orElse(null)
                : null;
        notificationService.sendInternalNotification(referenceCheck.getRequestedBy(),
                "Reference check still awaiting response",
                String.format("%s still hasn't completed the reference check for %s. Consider calling them.",
                        referenceCheck.getRefereeName(), resolveCandidateName(application)),
                NotificationType.REFERENCE_CHECK_NO_RESPONSE, NotificationPriority.MEDIUM);
    }

    private boolean sendReminderEmail(ReferenceCheck referenceCheck, Application application, String candidateName) {
        try {
            String link = referenceCheckPublicLink(referenceCheck.getAccessToken());
            if (link == null) {
                logger.error("Cannot build reference-check reminder link for request {} — APP_URL unset/"
                        + "unparseable or tenant subdomain unresolved; reminder not sent.", referenceCheck.getId());
                return false;
            }
            String jobTitle = application != null && application.getJobTitle() != null
                    ? application.getJobTitle() : null;
            String subject = "Reminder: reference request for " + candidateName;
            String roleClause = jobTitle != null
                    ? " for their application for the role of " + EmailBrandKit.bold(jobTitle)
                    : " for their application";
            String body = EmailBrandKit.paragraphOf("Dear ", EmailBrandKit.bold(referenceCheck.getRefereeName()), ",")
                    + EmailBrandKit.paragraphOf("This is a reminder that ", EmailBrandKit.bold(candidateName),
                            " has listed you as a reference", roleClause,
                            ", and we have not yet received your response.")
                    + EmailBrandKit.paragraph("Please complete the short reference form using the link below. "
                            + "This link is for your use only.")
                    + EmailBrandKit.cta("Complete the reference form", link)
                    + EmailBrandKit.signOff();
            String emailHtml = new EmailBrandKit(appUrl).render("Reminder", subject, body);
            return emailService.sendEmail(referenceCheck.getRefereeEmail(), subject, emailHtml);
        } catch (RuntimeException e) {
            logger.error("Error sending reference-check reminder for request {}: {}",
                    referenceCheck.getId(), e.getMessage(), e);
            return false;
        }
    }

    @Transactional(readOnly = true)
    public long countCompleted(String applicationId) {
        return referenceCheckRepository.findByApplicationIdOrderByCreatedAtDesc(applicationId).stream()
                .filter(rc -> rc.getStatus() == ReferenceCheckStatus.COMPLETED)
                .count();
    }

    /**
     * The pipeline-gate enforcement called from {@code ApplicationLifecycleGuard} alongside (not
     * instead of) the existing DOTS-mediated {@code enforceBackgroundCheckCompletion} — the two
     * are independent controls. Resolves the owning requisition's
     * {@code requiredReferenceCheckCount} (default {@value #DEFAULT_REQUIRED_REFERENCE_CHECK_COUNT}
     * when unset) and refuses the transition if fewer reference checks are {@code COMPLETED}.
     * <p>
     * Mirrors {@code DotsAfricaService.enforceBackgroundCheckCompletion}'s shape (resolve
     * requirement → count what exists → throw with a specific message) rather than inventing a
     * different error convention.
     */
    public void enforceReferenceCheckCompletion(Application application) {
        int required = resolveRequiredReferenceCheckCount(application);
        if (required <= 0) {
            return;
        }

        long completed = countCompleted(application.getId());
        if (completed < required) {
            throw new IllegalStateException(
                    String.format("Cannot progress — %d of %d required reference checks completed.",
                            completed, required));
        }
    }

    private int resolveRequiredReferenceCheckCount(Application application) {
        JobPosting jobPosting = jobPostingResolver.resolve(application).orElse(null);
        if (jobPosting == null || jobPosting.getRequisitionId() == null) {
            return DEFAULT_REQUIRED_REFERENCE_CHECK_COUNT;
        }
        return requisitionRepository.findById(jobPosting.getRequisitionId())
                .map(Requisition::getRequiredReferenceCheckCount)
                .orElse(DEFAULT_REQUIRED_REFERENCE_CHECK_COUNT);
    }

    /** Batched, for the pipeline board — register #84, mirrors the shape of the existing DOTS
     *  summary endpoint so the board does not pay an N+1 fetching this per card. */
    @Transactional(readOnly = true)
    public Map<String, ReferenceCheckSummary> summaryFor(List<String> applicationIds) {
        Map<String, ReferenceCheckSummary> result = new HashMap<>();
        for (String applicationId : applicationIds) {
            Application application = applicationRepository.findById(applicationId).orElse(null);
            int required = application != null ? resolveRequiredReferenceCheckCount(application) : 0;
            long completed = countCompleted(applicationId);
            result.put(applicationId, new ReferenceCheckSummary(required, completed));
        }
        return result;
    }

    /** {@code required}: resolved from the owning requisition, defaulting to
     *  {@value #DEFAULT_REQUIRED_REFERENCE_CHECK_COUNT}. {@code completed}: how many
     *  {@code ReferenceCheck} records for the application are {@code COMPLETED}. */
    public record ReferenceCheckSummary(int required, long completed) {
    }

    private boolean sendSelfServiceEmail(ReferenceCheck referenceCheck, Application application) {
        try {
            String link = referenceCheckPublicLink(referenceCheck.getAccessToken());
            if (link == null) {
                logger.error("Cannot build reference-check link for request {} — APP_URL unset/unparseable "
                        + "or tenant subdomain unresolved; email not sent.", referenceCheck.getId());
                return false;
            }
            String candidateName = resolveCandidateName(application);
            String subject = "Reference request for " + candidateName;
            String body = EmailBrandKit.paragraphOf("Dear ", EmailBrandKit.bold(referenceCheck.getRefereeName()), ",")
                    + EmailBrandKit.paragraphOf(EmailBrandKit.bold(candidateName),
                            " has listed you as a reference for their application for the role of ",
                            EmailBrandKit.bold(application.getJobTitle()), ".")
                    + EmailBrandKit.paragraph("Please complete the short reference form using the link below. "
                            + "This link is for your use only and expires in " + TOKEN_VALIDITY_DAYS + " days.")
                    + EmailBrandKit.cta("Complete the reference form", link)
                    + EmailBrandKit.signOff();
            String emailHtml = new EmailBrandKit(appUrl).render("Reference request", subject, body);
            return emailService.sendEmail(referenceCheck.getRefereeEmail(), subject, emailHtml);
        } catch (RuntimeException e) {
            logger.error("Error sending reference-check email for request {}: {}",
                    referenceCheck.getId(), e.getMessage(), e);
            return false;
        }
    }

    /**
     * Built from the tenant's own subdomain, not from {@code APP_URL} alone — same reasoning as
     * {@code ReportScheduleRunner.reportsUrl}: {@code APP_URL} is the bare domain, and sending
     * every tenant's referees to the same host would land them on someone else's front door.
     * Frontend route is a standalone page outside the authenticated app shell (register #82) —
     * {@code ShumelaHireFrontendStack}'s CloudFront Functions need a matching rewrite rule for
     * {@code /reference-check/<token>}, the same way {@code /apply/<id>} has one, or this link
     * 404s at the CDN before it ever reaches the SPA.
     * <p>
     * Returns {@code null} rather than guessing when the base URL is unset/unparseable or the
     * tenant has no subdomain — no link at all beats a link that 404s.
     */
    private String referenceCheckPublicLink(String token) {
        if (appUrl == null || appUrl.isBlank()) {
            return null;
        }
        try {
            URI base = URI.create(appUrl.trim());
            String host = base.getHost();
            String scheme = base.getScheme();
            if (host == null || scheme == null) {
                return null;
            }
            String subdomain = tenantRepository.findById(TenantContext.requireCurrentTenant())
                    .map(Tenant::getSubdomain)
                    .orElse(null);
            String target = (subdomain == null || subdomain.isBlank() || host.startsWith(subdomain + "."))
                    ? host
                    : subdomain + "." + host;
            return scheme + "://" + target + "/reference-check/" + token;
        } catch (RuntimeException e) {
            logger.warn("Could not build reference-check link from APP_URL={}: {}", appUrl, e.getMessage());
            return null;
        }
    }

    private String generateToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
