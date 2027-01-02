package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.*;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.NotificationDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import com.arthmatic.shumelahire.service.email.EmailTemplateRenderer;
import com.arthmatic.shumelahire.service.email.EmailTemplateRenderer.RenderedEmail;
import com.arthmatic.shumelahire.service.integration.EmailService;
import com.arthmatic.shumelahire.service.integration.MsTeamsService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@Transactional
public class NotificationService {

    private static final Logger logger = LoggerFactory.getLogger(NotificationService.class);

    @Autowired
    private NotificationDataRepository notificationRepository;

    @Autowired
    private ApplicantDataRepository applicantRepository;

    @Autowired
    private UserDataRepository userRepository;

    @Autowired
    private AuditLogService auditLogService;

    @Autowired(required = false)
    private SqsClient sqsClient;

    @Autowired
    private EmailService emailService;

    @Autowired(required = false)
    private MsTeamsService msTeamsService;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private EmailTemplateRenderer emailTemplateRenderer;

    @Value("${notification.email.enabled:true}")
    private boolean emailEnabled;

    @Value("${notification.sqs.enabled:false}")
    private boolean sqsEnabled;

    @Value("${notification.sqs.queue-url:}")
    private String sqsQueueUrl;

    @Async
    public void notifyApplicationSubmitted(Application application) {
        logger.info("Sending application submitted notification for application {}", application.getId());

        Map<String, String> fields = new HashMap<>();
        fields.put("candidateName", candidateNameOf(application));
        fields.put("jobTitle", application.getJobTitle());
        fields.put("department", application.getDepartment());
        fields.put("applicationId", application.getId());
        fields.put("submittedAt", String.valueOf(application.getSubmittedAt()));
        RenderedEmail rendered = emailTemplateRenderer.render(
                EmailTemplateKind.APPLICATION_SUBMITTED, fields, null);

        sendNotification(application.getApplicant().getId(), rendered.subject(), rendered.plainText(),
                        NotificationChannel.EMAIL, "APPLICATION_SUBMITTED", rendered.html());
    }

    @Async
    public void notifyStatusChange(Application application, ApplicationStatus previousStatus) {
        logger.info("Sending status change notification for application {} from {} to {}",
                   application.getId(), previousStatus, application.getStatus());

        Map<String, String> fields = new HashMap<>();
        fields.put("candidateName", candidateNameOf(application));
        fields.put("jobTitle", application.getJobTitle());
        fields.put("statusDisplayName", getStatusDisplayName(application.getStatus()));
        RenderedEmail rendered = emailTemplateRenderer.render(EmailTemplateKind.APPLICATION_STATUS_CHANGED,
                fields, statusConditionKey(application.getStatus()));

        sendNotification(application.getApplicant().getId(), rendered.subject(), rendered.plainText(),
                        NotificationChannel.EMAIL, "STATUS_CHANGE", rendered.html());
    }

    /**
     * The render-context key for {@link EmailTemplateKind#APPLICATION_STATUS_CHANGED}'s
     * conditional clauses. {@code OFFER_PENDING} and {@code OFFERED} share one key because the
     * real subject/body switches this replaces always treated them as one case
     * ({@code case OFFER_PENDING, OFFERED ->}) — splitting them here would silently change which
     * clause a template author is even able to target.
     */
    private String statusConditionKey(ApplicationStatus status) {
        return switch (status) {
            case OFFER_PENDING, OFFERED -> "STATUS_OFFER_PENDING_OR_OFFERED";
            default -> "STATUS_" + status.name();
        };
    }

    @Async
    public void notifyInterviewScheduled(Interview interview) {
        Application app = interview.getApplication();
        String roundLabel = interview.getRound().getDisplayName().toLowerCase();

        Map<String, String> fields = new HashMap<>();
        fields.put("candidateName", candidateNameOf(app));
        fields.put("jobTitle", app.getJobTitle());
        fields.put("interviewRound", roundLabel);
        fields.put("interviewDate", String.valueOf(interview.getScheduledAt()));
        RenderedEmail rendered = emailTemplateRenderer.render(EmailTemplateKind.INTERVIEW_SCHEDULED, fields, null);

        sendNotificationDirect(app.getApplicant().getId(), rendered.subject(), rendered.plainText(),
            NotificationType.INTERVIEW_SCHEDULED, NotificationPriority.HIGH, rendered.html());
    }

    @Async
    public void notifyApplicationWithdrawn(Application application) {
        logger.info("Sending withdrawal notification for application {}", application.getId());

        Map<String, String> fields = new HashMap<>();
        fields.put("candidateName", candidateNameOf(application));
        fields.put("jobTitle", application.getJobTitle());
        fields.put("applicationId", application.getId());
        fields.put("withdrawnAt", String.valueOf(application.getWithdrawnAt()));
        fields.put("withdrawalReason", String.valueOf(application.getWithdrawalReason()));
        RenderedEmail rendered = emailTemplateRenderer.render(
                EmailTemplateKind.APPLICATION_WITHDRAWN, fields, null);

        sendNotification(application.getApplicant().getId(), rendered.subject(), rendered.plainText(),
                        NotificationChannel.EMAIL, "APPLICATION_WITHDRAWN", rendered.html());
    }

    @Async
    public void notifyApplicationShortlisted(Application application) {
        logger.info("Sending shortlist notification for application {}", application.getId());

        Map<String, String> fields = new HashMap<>();
        fields.put("candidateName", candidateNameOf(application));
        fields.put("jobTitle", application.getJobTitle());
        fields.put("department", application.getDepartment());
        fields.put("applicationId", application.getId());
        RenderedEmail rendered = emailTemplateRenderer.render(
                EmailTemplateKind.APPLICATION_SHORTLISTED, fields, null);

        sendNotification(application.getApplicant().getId(), rendered.subject(), rendered.plainText(),
                        NotificationChannel.EMAIL, "APPLICATION_SHORTLISTED", rendered.html());
    }

    // --- Consent notifications ---

    /**
     * Informational only — the e-signature provider (DocuSign/Kofax) emails the signer
     * directly with their own signing link. This just tells the candidate to expect it.
     */
    @Async
    public void notifyConsentFormSent(ConsentRequest consent, Application application) {
        logger.info("Sending consent-form notification for request {} (application {})",
                consent.getId(), application.getId());

        Map<String, String> fields = new HashMap<>();
        fields.put("candidateName", candidateNameOf(application));
        fields.put("consentType", consent.getConsentType().getDisplayName());
        fields.put("jobTitle", application.getJobTitle());
        RenderedEmail rendered = emailTemplateRenderer.render(EmailTemplateKind.CONSENT_FORM_SENT, fields, null);

        sendNotification(application.getApplicant().getId(), rendered.subject(), rendered.plainText(),
                        NotificationChannel.EMAIL, "CONSENT_FORM_SENT", rendered.html());
    }

    // --- Interview notifications ---

    @Async
    public void notifyInterviewRescheduled(Interview interview) {
        Application app = interview.getApplication();
        Map<String, String> fields = new HashMap<>();
        fields.put("candidateName", candidateNameOf(app));
        fields.put("jobTitle", app.getJobTitle());
        fields.put("interviewDate", String.valueOf(interview.getScheduledAt()));
        fields.put("rescheduleReason", String.valueOf(interview.getRescheduleReason()));
        RenderedEmail rendered = emailTemplateRenderer.render(
                EmailTemplateKind.INTERVIEW_RESCHEDULED, fields, null);

        sendNotificationDirect(app.getApplicant().getId(), rendered.subject(), rendered.plainText(),
            NotificationType.INTERVIEW_RESCHEDULED, NotificationPriority.HIGH, rendered.html());
    }

    @Async
    public void notifyInterviewCancelled(Interview interview) {
        Application app = interview.getApplication();
        Map<String, String> fields = new HashMap<>();
        fields.put("candidateName", candidateNameOf(app));
        fields.put("jobTitle", app.getJobTitle());
        fields.put("cancellationReason", String.valueOf(interview.getCancellationReason()));
        RenderedEmail rendered = emailTemplateRenderer.render(
                EmailTemplateKind.INTERVIEW_CANCELLED, fields, null);

        sendNotificationDirect(app.getApplicant().getId(), rendered.subject(), rendered.plainText(),
            NotificationType.INTERVIEW_CANCELLED, NotificationPriority.HIGH, rendered.html());
    }

    @Async
    public void notifyInterviewCompleted(Interview interview) {
        Application app = interview.getApplication();
        Map<String, String> fields = new HashMap<>();
        fields.put("candidateName", candidateNameOf(app));
        fields.put("jobTitle", app.getJobTitle());
        RenderedEmail rendered = emailTemplateRenderer.render(
                EmailTemplateKind.INTERVIEW_COMPLETED, fields, null);

        sendNotificationDirect(app.getApplicant().getId(), rendered.subject(), rendered.plainText(),
            NotificationType.INTERVIEW_COMPLETED, NotificationPriority.MEDIUM, rendered.html());
    }

    /**
     * Tell the panel their booking changed.
     *
     * <p>Every interview notification wrote to the candidate and nobody else — so a panel whose
     * interview was moved, cancelled or postponed found out by turning up, or not turning up. The
     * candidate is told as a courtesy; the panel has to act on it.
     *
     * <p>In-app rather than email, matching how the panel is contacted elsewhere
     * ({@code notifyInterviewFeedbackRequested}). Nothing here reaches the candidate — that is
     * each caller's own, separate notification.
     */
    @Async
    public void notifyPanelOfBookingChange(Interview interview, Set<String> panelistUserIds,
                                           String subject, String detail, NotificationType type) {
        if (panelistUserIds == null || panelistUserIds.isEmpty()) {
            return;
        }
        Application app = interview.getApplication();
        String message = String.format("%s — %s with %s.%s",
                interview.getTitle() == null ? "An interview" : interview.getTitle(),
                detail,
                candidateNameOf(app),
                interview.getScheduledAt() == null ? "" : " Now: " + interview.getScheduledAt() + ".");
        for (String panelist : panelistUserIds) {
            sendInternalNotification(panelist, subject, message, type, NotificationPriority.HIGH);
        }
    }

    /**
     * Postponing told nobody at all — not the candidate, not the panel. The candidate half is here;
     * the panel half goes through {@link #notifyPanelOfBookingChange}.
     */
    @Async
    /**
     * Tells whoever booked the interview that the candidate did not attend.
     *
     * <p>Register #131. <b>Deliberately not sent to the candidate.</b> Cancelling, rescheduling and
     * postponing all write to the candidate because they are logistics changes the candidate has to
     * act on. A no-show is not a logistics change — it is an assertion about their conduct, and an
     * automated "you did not attend" to somebody who phoned in sick, to a number nobody recorded,
     * is the kind of message that ends up in front of a review panel. Whether IDC wants the
     * candidate told is a policy question flagged in the plan, not a default to assume.
     *
     * <p>It goes to the booking coordinator rather than the panel because they are the one who has
     * to decide what happens next — another date, or an ended candidacy. The panellist who marked it
     * already knows; notifying them about their own action is noise.
     */
    public void notifyInterviewNoShow(Interview interview, String markedBy) {
        Application app = interview.getApplication();
        String role = app == null || app.getJobTitle() == null ? "the position" : app.getJobTitle();
        String when = interview.getScheduledAt() == null
                ? "" : " on " + interview.getScheduledAt().toLocalDate();

        // The coordinator, because they are the one who has to decide what happens next. Skipped
        // when they marked it themselves — notifying somebody about their own action is noise.
        String coordinator = interview.getCreatedBy();
        if (coordinator != null && !coordinator.equals(markedBy)) {
            String message = String.format(
                "%s did not attend their interview for '%s'%s.\n\nNothing has been decided about the "
                + "application — it is still at the interview stage. Rebook it, or end the candidacy "
                + "with a reason.",
                candidateNameOf(app), role, when);
            // sendInternalNotification, not sendNotificationDirect. The latter resolves its
            // recipient through applicantRepository and throws — caught and logged — when the id is
            // not an applicant. A coordinator is a User, so register #131 shipped this notification
            // straight into that swallowed path and it never reached anybody. Same mistake is not
            // possible for the candidate below, who genuinely is an applicant.
            sendInternalNotification(coordinator, "Candidate did not attend", message,
                NotificationType.INTERVIEW_NO_SHOW, NotificationPriority.HIGH);
        }

        // The candidate. Arthur's decision, 28 Dec, reversing the default this was built with.
        //
        // The concern that led to withholding it was real — an automated "you did not attend" to
        // somebody who phoned in sick, to a number nobody logged, is a message that ends up in front
        // of a review panel. That is answered in the wording rather than by staying silent: it
        // reports what the record says instead of asserting what they did, states plainly that no
        // decision has been taken (true — marking the interview and ending the candidacy are
        // separate acts), and gives them a route to correct it. A candidate who was genuinely
        // unable to attend is better served by being told than by finding out later.
        if (app != null && app.getApplicant() != null && app.getApplicant().getId() != null) {
            Map<String, String> fields = new HashMap<>();
            fields.put("candidateName", candidateNameOf(app));
            fields.put("jobTitle", role);
            fields.put("noShowWhen", when);
            RenderedEmail rendered = emailTemplateRenderer.render(EmailTemplateKind.INTERVIEW_NO_SHOW, fields, null);

            sendNotificationDirect(app.getApplicant().getId(), rendered.subject(), rendered.plainText(),
                NotificationType.INTERVIEW_NO_SHOW, NotificationPriority.HIGH, rendered.html());
        }
    }

    public void notifyInterviewPostponed(Interview interview, String reason) {
        Application app = interview.getApplication();
        Map<String, String> fields = new HashMap<>();
        fields.put("candidateName", candidateNameOf(app));
        fields.put("jobTitle", app == null ? "the position" : app.getJobTitle());
        fields.put("postponeReason", reason == null || reason.isBlank() ? "Not stated" : reason);
        RenderedEmail rendered = emailTemplateRenderer.render(EmailTemplateKind.INTERVIEW_POSTPONED, fields, null);

        sendNotificationDirect(app.getApplicant().getId(), rendered.subject(), rendered.plainText(),
            NotificationType.INTERVIEW_POSTPONED, NotificationPriority.HIGH, rendered.html());
    }

    @Async
    public void notifyInterviewFeedbackRequested(Interview interview, Set<String> panelistUserIds) {
        Application app = interview.getApplication();
        String message = String.format(
            "Please submit your feedback for the interview with %s for the position '%s'.",
            candidateNameOf(app), app == null ? "the position" : app.getJobTitle());
        for (String panelistUserId : panelistUserIds) {
            sendInternalNotification(panelistUserId, "Feedback Requested", message,
                NotificationType.INTERVIEW_FEEDBACK_REQUESTED, NotificationPriority.HIGH);
        }
    }

    // --- Applicant resolution -------------------------------------------------

    /**
     * The candidate's name for a notification body, or a neutral placeholder.
     *
     * <p>An {@link Offer} loaded for a state change carries only a stub association — the
     * repository does not hydrate the application or the applicant on {@code findById}. Reaching
     * straight through {@code app.getApplicant().getFullName()} therefore threw and, because the
     * notification is the last statement in the lifecycle method, the state change was already
     * committed by the time it blew up. The caller saw a 400 for an operation that had succeeded.</p>
     */
    private String candidateNameOf(Application app) {
        if (app == null || app.getApplicant() == null) {
            return "the candidate";
        }
        // Composed here rather than via getFullName(), which concatenates without null checks and
        // returns the literal "null null" for an empty applicant — that string has a habit of
        // reaching a candidate's inbox as "Dear null null".
        Applicant applicant = app.getApplicant();
        String first = applicant.getName() == null ? "" : applicant.getName().trim();
        String last = applicant.getSurname() == null ? "" : applicant.getSurname().trim();
        String full = (first + " " + last).trim();
        return full.isEmpty() ? "the candidate" : full;
    }

    /**
     * The applicant's id, or {@code null} when the association was never hydrated.
     *
     * <p>Callers must skip the notification on {@code null}: a candidate-facing message with no
     * recipient has nowhere to go, and inventing one would deliver another candidate's offer.</p>
     */
    private String applicantIdOf(Application app) {
        return (app == null || app.getApplicant() == null) ? null : app.getApplicant().getId();
    }

    // --- Offer notifications ---

    @Async
    public void notifyOfferExtended(Offer offer) {
        Application app = offer.getApplication();
        String recipientId = applicantIdOf(app);
        if (recipientId == null) {
            logger.warn("Offer {} extended but the applicant is not resolvable — candidate notification skipped",
                offer.getOfferNumber());
            return;
        }
        Map<String, String> fields = new HashMap<>();
        fields.put("candidateName", candidateNameOf(app));
        fields.put("jobTitle", offer.getJobTitle());
        fields.put("department", offer.getDepartment());
        RenderedEmail rendered = emailTemplateRenderer.render(EmailTemplateKind.OFFER_EXTENDED, fields, null);

        sendNotificationDirect(recipientId, rendered.subject(), rendered.plainText(),
            NotificationType.OFFER_EXTENDED, NotificationPriority.HIGH, rendered.html());
    }

    @Async
    public void notifyOfferAccepted(Offer offer) {
        Application app = offer.getApplication();
        sendInternalNotification(offer.getCreatedBy(),
            "Offer Accepted",
            String.format("Candidate %s has accepted the offer for '%s'.",
                candidateNameOf(app), offer.getJobTitle()),
            NotificationType.OFFER_ACCEPTED, NotificationPriority.HIGH);
    }

    @Async
    public void notifyOfferDeclined(Offer offer) {
        Application app = offer.getApplication();
        sendInternalNotification(offer.getCreatedBy(),
            "Offer Declined",
            String.format("Candidate %s has declined the offer for '%s'. Reason: %s",
                candidateNameOf(app), offer.getJobTitle(),
                offer.getRejectionReason() != null ? offer.getRejectionReason() : "Not specified"),
            NotificationType.OFFER_DECLINED, NotificationPriority.HIGH);
    }

    @Async
    public void notifyOfferNegotiation(Offer offer) {
        Application app = offer.getApplication();
        sendInternalNotification(offer.getCreatedBy(),
            "Offer Under Negotiation",
            String.format("Candidate %s has initiated negotiation for the offer for '%s'.",
                candidateNameOf(app), offer.getJobTitle()),
            NotificationType.OFFER_NEGOTIATION, NotificationPriority.MEDIUM);
    }

    @Async
    public void notifyOfferExpired(Offer offer) {
        Application app = offer.getApplication();
        sendInternalNotification(offer.getCreatedBy(),
            "Offer Expired",
            String.format("The offer for %s (%s) has expired without a response.",
                candidateNameOf(app), offer.getJobTitle()),
            NotificationType.OFFER_EXPIRED, NotificationPriority.MEDIUM);
    }

    @Async
    public void notifyOfferWithdrawn(Offer offer) {
        Application app = offer.getApplication();
        String recipientId = applicantIdOf(app);
        if (recipientId == null) {
            logger.warn("Offer {} withdrawn but the applicant is not resolvable — candidate notification skipped",
                offer.getOfferNumber());
            return;
        }
        Map<String, String> fields = new HashMap<>();
        fields.put("candidateName", candidateNameOf(app));
        fields.put("jobTitle", offer.getJobTitle());
        RenderedEmail rendered = emailTemplateRenderer.render(EmailTemplateKind.OFFER_WITHDRAWN, fields, null);

        sendNotificationDirect(recipientId, rendered.subject(), rendered.plainText(),
            NotificationType.OFFER_WITHDRAWN, NotificationPriority.HIGH, rendered.html());
    }

    // --- Job posting notifications ---

    @Async
    public void notifyJobPublished(JobPosting jobPosting) {
        sendInternalNotification(jobPosting.getCreatedBy(),
            "Job Published",
            String.format("The job posting '%s' has been published and is now visible to candidates.",
                jobPosting.getTitle()),
            NotificationType.JOB_PUBLISHED, NotificationPriority.MEDIUM);
    }

    @Async
    public void notifyJobClosed(JobPosting jobPosting) {
        sendInternalNotification(jobPosting.getCreatedBy(),
            "Job Closed",
            String.format("The job posting '%s' has been closed and is no longer accepting applications.",
                jobPosting.getTitle()),
            NotificationType.JOB_CLOSED, NotificationPriority.LOW);
    }

    // --- Approval notifications ---

    @Async
    public void notifyApprovalRequired(String recipientId, String itemType, String itemTitle) {
        sendInternalNotification(recipientId,
            "Approval Required",
            String.format("A %s '%s' requires your approval.", itemType, itemTitle),
            NotificationType.APPROVAL_REQUIRED, NotificationPriority.HIGH);
    }

    @Async
    public void notifyApprovalGranted(String recipientId, String itemType, String itemTitle) {
        sendInternalNotification(recipientId,
            "Approval Granted",
            String.format("Your %s '%s' has been approved.", itemType, itemTitle),
            NotificationType.APPROVAL_GRANTED, NotificationPriority.MEDIUM);
    }

    @Async
    public void notifyApprovalDenied(String recipientId, String itemType, String itemTitle, String reason) {
        sendInternalNotification(recipientId,
            "Approval Denied",
            String.format("Your %s '%s' has been denied. Reason: %s", itemType, itemTitle,
                reason != null ? reason : "Not specified"),
            NotificationType.APPROVAL_DENIED, NotificationPriority.HIGH);
    }

    // --- Shortlist approval notifications ---
    //
    // Separate from the three generic methods above rather than reusing them with email added:
    // those are also called from unrelated approval flows (requisitions, offers), and this
    // codebase's own established fix for this exact shape of bug — the shortlist-pack role
    // override, see VacancyReportController — is to make the divergent case its own thing rather
    // than silently changing a shared default's behaviour for every existing caller.

    /** The Hiring Manager (or Admin standing in for one) whose sign-off a shortlist is waiting on. */
    @Async
    public void notifyShortlistApprovalRequired(String hiringManagerId, String candidateName, String jobTitle) {
        Map<String, String> fields = Map.of("candidateName", candidateName, "jobTitle", jobTitle);
        RenderedEmail rendered = emailTemplateRenderer.render(
                EmailTemplateKind.SHORTLIST_APPROVAL_REQUIRED, fields, null);

        sendInternalNotification(hiringManagerId, rendered.subject(), rendered.plainText(),
            NotificationType.APPROVAL_REQUIRED, NotificationPriority.HIGH);
        sendStaffEmail(hiringManagerId, rendered.subject(), rendered.html());
    }

    /** Back to whoever made the original shortlist call, once the Hiring Manager approves it. */
    @Async
    public void notifyShortlistApproved(String recipientId, String candidateName, String jobTitle) {
        Map<String, String> fields = Map.of("candidateName", candidateName, "jobTitle", jobTitle);
        RenderedEmail rendered = emailTemplateRenderer.render(
                EmailTemplateKind.SHORTLIST_APPROVAL_APPROVED, fields, null);

        sendInternalNotification(recipientId, rendered.subject(), rendered.plainText(),
            NotificationType.APPROVAL_GRANTED, NotificationPriority.MEDIUM);
        sendStaffEmail(recipientId, rendered.subject(), rendered.html());
    }

    /** Back to whoever made the original shortlist call, once the Hiring Manager rejects it. */
    @Async
    public void notifyShortlistRejected(String recipientId, String candidateName, String jobTitle, String reason) {
        Map<String, String> fields = new HashMap<>();
        fields.put("candidateName", candidateName);
        fields.put("jobTitle", jobTitle);
        fields.put("reason", reason != null && !reason.isBlank() ? reason : "Not specified");
        RenderedEmail rendered = emailTemplateRenderer.render(
                EmailTemplateKind.SHORTLIST_APPROVAL_REJECTED, fields, null);

        sendInternalNotification(recipientId, rendered.subject(), rendered.plainText(),
            NotificationType.APPROVAL_DENIED, NotificationPriority.HIGH);
        sendStaffEmail(recipientId, rendered.subject(), rendered.html());
    }

    /**
     * Email for an internal user by id, resolved through {@link UserDataRepository} rather than a
     * passed-in address — every other email in this class goes to a candidate whose email the
     * caller already had off an {@code Applicant}; a Hiring Manager or Recruiter is reached by
     * user id instead, so this is the one lookup specific to staff recipients.
     */
    private void sendStaffEmail(String userId, String subject, String emailHtml) {
        if (userId == null) return;
        userRepository.findById(userId).ifPresent(user -> {
            if (user.getEmail() != null && !user.getEmail().isBlank()) {
                sendEmail(user.getEmail(), subject, emailHtml);
            }
        });
    }

    // --- Pipeline notifications ---

    @Async
    public void notifyApplicationRejected(Application application) {
        Map<String, String> fields = new HashMap<>();
        fields.put("candidateName", candidateNameOf(application));
        fields.put("jobTitle", application.getJobTitle());
        RenderedEmail rendered = emailTemplateRenderer.render(EmailTemplateKind.APPLICATION_REJECTED, fields, null);

        sendNotificationDirect(application.getApplicant().getId(), rendered.subject(), rendered.plainText(),
            NotificationType.APPLICATION_REJECTED, NotificationPriority.HIGH, rendered.html());
    }

    @Async
    public void notifyPipelineStageChanged(Application application, String fromStage, String toStage) {
        sendInternalNotification(application.getApplicant().getId(),
            "Pipeline Stage Changed",
            String.format("Your application for '%s' has moved from %s to %s.",
                application.getJobTitle(), fromStage, toStage),
            NotificationType.PIPELINE_STAGE_CHANGED, NotificationPriority.MEDIUM);
    }

    // --- Direct notification helpers ---

    private void sendNotificationDirect(String applicantId, String subject, String message,
                                        NotificationType type, NotificationPriority priority,
                                        String emailHtmlOverride) {
        try {
            Applicant applicant = applicantRepository.findById(applicantId)
                    .orElseThrow(() -> new IllegalArgumentException("Applicant not found: " + applicantId));

            Notification notification = new Notification();
            notification.setRecipientId(applicantId);
            notification.setType(type);
            notification.setChannel(NotificationChannel.EMAIL);
            notification.setPriority(priority);
            notification.setTitle(subject);
            notification.setMessage(message);
            notification.setEmailTo(applicant.getEmail());
            notification.setEmailSubject(subject);

            boolean sent = false;
            try {
                if (sqsEnabled && sqsClient != null && !sqsQueueUrl.isEmpty()) {
                    sent = publishToSqs(applicant, subject, message, NotificationChannel.EMAIL, type.name());
                } else {
                    sent = sendEmail(applicant.getEmail(), subject, emailHtmlOverride);
                }
            } catch (Exception e) {
                logger.error("Error sending notification to applicant {}: {}", applicantId, e.getMessage());
                notification.setDeliveryError(e.getMessage());
            }

            notification.setIsDelivered(sent);
            notification.setDeliveredAt(sent ? LocalDateTime.now() : null);
            notificationRepository.save(notification);

            logger.info("Notification {} for applicant {} - Status: {}", type, applicantId, sent ? "SENT" : "FAILED");
        } catch (Exception e) {
            logger.error("Failed to send {} notification to applicant {}: {}", type, applicantId, e.getMessage(), e);
        }
    }

    public void sendInternalNotification(String recipientId, String title, String message,
                                         NotificationType type, NotificationPriority priority) {
        sendInternalNotification(recipientId, title, message, type, priority, null, null);
    }

    /** As above, with a link the reader can follow to the record the notice is about. */
    public void sendInternalNotification(String recipientId, String title, String message,
                                         NotificationType type, NotificationPriority priority,
                                         String actionUrl, String actionLabel) {
        try {
            Notification notification = new Notification();
            notification.setRecipientId(recipientId);
            notification.setType(type);
            notification.setChannel(NotificationChannel.IN_APP);
            notification.setPriority(priority);
            notification.setTitle(title);
            notification.setMessage(message);
            notification.setActionUrl(actionUrl);
            notification.setActionLabel(actionLabel);
            notification.setIsDelivered(true);
            notification.setDeliveredAt(LocalDateTime.now());

            notificationRepository.save(notification);

            logger.info("Internal notification {} for user {} saved", type, recipientId);
        } catch (Exception e) {
            logger.error("Failed to save internal notification for user {}: {}", recipientId, e.getMessage(), e);
        }
    }

    /**
     * Tell a candidate their talent pool entry is due to be deleted, and how to stay.
     *
     * <p>The point of the notice is not politeness, it is consent. POPIA lets a recruiter keep a
     * candidate on file for future opportunities where there is a basis for it; asking converts a
     * retention liability into a pool of people who have actually said yes.
     *
     * <p>Throws if the entry has no applicant to write to. The caller stamps
     * {@code retentionNoticeSentAt} only after this returns, so a failure leaves the entry due a
     * notice next run rather than starting a deletion clock on a warning nobody received.
     */
    public void notifyTalentPoolRetentionExpiring(TalentPoolEntry entry, int noticeDays) {
        if (entry == null || entry.getApplicant() == null || entry.getApplicant().getId() == null) {
            throw new IllegalArgumentException(
                    "Cannot send a retention notice for an entry with no applicant");
        }

        String poolName = entry.getTalentPool() != null && entry.getTalentPool().getPoolName() != null
                ? entry.getTalentPool().getPoolName()
                : "our talent pool";

        String candidateName = entry.getApplicant().getName() != null ? entry.getApplicant().getName() : "Candidate";
        Map<String, String> fields = new HashMap<>();
        fields.put("candidateName", candidateName);
        fields.put("poolName", poolName);
        fields.put("noticeDays", String.valueOf(noticeDays));
        RenderedEmail rendered = emailTemplateRenderer.render(
                EmailTemplateKind.TALENT_POOL_RETENTION_EXPIRING, fields, null);

        sendNotification(entry.getApplicant().getId(), rendered.subject(), rendered.plainText(),
                        NotificationChannel.EMAIL, "TALENT_POOL_RETENTION_EXPIRING", rendered.html());
    }

    private void sendNotification(String applicantId, String subject, String message,
                                 NotificationChannel channel, String eventType, String emailHtmlOverride) {
        try {
            Applicant applicant = applicantRepository.findById(applicantId)
                    .orElseThrow(() -> new IllegalArgumentException("Applicant not found: " + applicantId));

            NotificationType notificationType = mapEventTypeToNotificationType(eventType);

            Notification notification = new Notification();
            notification.setRecipientId(applicantId);
            notification.setType(notificationType);
            notification.setChannel(channel);
            notification.setPriority(getNotificationPriority(notificationType));
            notification.setTitle(subject);
            notification.setMessage(message);

            switch (channel) {
                case EMAIL:
                    notification.setEmailTo(applicant.getEmail());
                    notification.setEmailSubject(subject);
                    break;
                case IN_APP:
                case PUSH:
                case WEBHOOK:
                case MS_TEAMS:
                case BROWSER:
                    break;
            }

            boolean sent = false;
            String errorMessage = null;

            try {
                if (sqsEnabled && sqsClient != null && !sqsQueueUrl.isEmpty()) {
                    sent = publishToSqs(applicant, subject, message, channel, eventType);
                } else {
                    switch (channel) {
                        case EMAIL:
                            sent = sendEmail(applicant.getEmail(), subject, emailHtmlOverride);
                            break;
                        case IN_APP:
                            sent = true;
                            break;
                        case MS_TEAMS:
                            sent = msTeamsService != null && msTeamsService.sendNotification(subject, message, null);
                            break;
                        case PUSH:
                        case WEBHOOK:
                        case BROWSER:
                            sent = true;
                            break;
                    }
                }
            } catch (Exception e) {
                logger.error("Error sending {} notification to applicant {}: {}",
                           channel, applicantId, e.getMessage());
                errorMessage = e.getMessage();
            }

            notification.setIsDelivered(sent);
            notification.setDeliveredAt(sent ? LocalDateTime.now() : null);
            notification.setDeliveryError(errorMessage);

            notificationRepository.save(notification);

            auditLogService.logApplicantAction(applicantId,
                sent ? "NOTIFICATION_SENT" : "NOTIFICATION_FAILED",
                "NOTIFICATION",
                channel + ": " + eventType + (errorMessage != null ? " - " + errorMessage : ""));

            logger.info("Notification {} for applicant {} via {} - Status: {}",
                       eventType, applicantId, channel, sent ? "SENT" : "FAILED");

        } catch (Exception e) {
            logger.error("Failed to send notification to applicant {}: {}", applicantId, e.getMessage(), e);
        }
    }

    private boolean publishToSqs(Applicant applicant, String subject, String message,
                                 NotificationChannel channel, String eventType) {
        try {
            Map<String, Object> sqsMessage = new HashMap<>();
            sqsMessage.put("channel", channel.name());
            sqsMessage.put("eventType", eventType);
            sqsMessage.put("subject", subject);
            sqsMessage.put("message", message);
            sqsMessage.put("recipientEmail", applicant.getEmail());
            sqsMessage.put("recipientPhone", applicant.getPhone());
            sqsMessage.put("recipientName", applicant.getFullName());
            sqsMessage.put("timestamp", LocalDateTime.now().toString());

            String messageBody = objectMapper.writeValueAsString(sqsMessage);

            sqsClient.sendMessage(SendMessageRequest.builder()
                    .queueUrl(sqsQueueUrl)
                    .messageBody(messageBody)
                    .messageGroupId(channel.name())
                    .build());

            logger.info("Published {} notification to SQS for {}", eventType, applicant.getEmail());
            return true;
        } catch (Exception e) {
            logger.error("Failed to publish to SQS: {}", e.getMessage());
            return false;
        }
    }

    /**
     * Every email this class sends now comes from {@link EmailTemplateRenderer} — the caller
     * always has a real rendered body in hand, so there is no auto-converted fallback to build
     * here anymore (that was {@code brandEmailBody}, which only ever existed to turn a plain
     * {@code String.format} message into branded HTML for composers that had not been migrated).
     */
    private boolean sendEmail(String email, String subject, String emailHtml) {
        if (!emailEnabled) {
            logger.info("Email sending is disabled - would send to {}: {}", email, subject);
            return true;
        }
        return emailService.sendEmail(email, subject, emailHtml);
    }

    @Transactional(readOnly = true)
    public List<Notification> getNotificationsForApplicant(String applicantId, int limit) {
        return notificationRepository.findByRecipientIdOrderByCreatedAtDesc(applicantId)
                .stream()
                .limit(limit)
                .toList();
    }

    public void markNotificationAsRead(String notificationId) {
        notificationRepository.findById(notificationId)
                .ifPresent(notification -> {
                    notification.markAsRead();
                    notificationRepository.save(notification);
                });
    }

    @Transactional(readOnly = true)
    public Page<Notification> getNotificationsForUser(String userId, Pageable pageable) {
        return notificationRepository.findByRecipientIdOrderByCreatedAtDesc(userId, pageable);
    }

    @Transactional(readOnly = true)
    public long getUnreadCount(String userId) {
        return notificationRepository.countUnreadByRecipient(userId);
    }

    public void markAllAsRead(String userId) {
        notificationRepository.markAllAsReadForRecipient(userId, LocalDateTime.now());
    }

    public void deleteNotification(String notificationId) {
        notificationRepository.deleteById(notificationId);
    }

    private NotificationType mapEventTypeToNotificationType(String eventType) {
        return switch (eventType) {
            case "APPLICATION_SUBMITTED" -> NotificationType.APPLICATION_SUBMITTED;
            case "STATUS_CHANGE" -> NotificationType.PIPELINE_STAGE_CHANGED;
            case "APPLICATION_WITHDRAWN" -> NotificationType.APPLICATION_WITHDRAWN;
            case "APPLICATION_SHORTLISTED" -> NotificationType.APPLICATION_APPROVED;
            case "CONSENT_FORM_SENT" -> NotificationType.CONSENT_FORM_SENT;
            default -> NotificationType.APPLICATION_VIEWED;
        };
    }

    private NotificationPriority getNotificationPriority(NotificationType type) {
        return switch (type) {
            case OFFER_EXTENDED, INTERVIEW_SCHEDULED, INTERVIEW_CANCELLED, INTERVIEW_RESCHEDULED,
                 APPLICATION_REJECTED, OFFER_WITHDRAWN, APPROVAL_REQUIRED, APPROVAL_DENIED -> NotificationPriority.HIGH;
            case APPLICATION_APPROVED, APPLICATION_SUBMITTED, INTERVIEW_COMPLETED,
                 INTERVIEW_FEEDBACK_REQUESTED, OFFER_ACCEPTED, OFFER_DECLINED,
                 OFFER_NEGOTIATION, APPROVAL_GRANTED, JOB_PUBLISHED, CONSENT_FORM_SENT -> NotificationPriority.MEDIUM;
            default -> NotificationPriority.LOW;
        };
    }


    private boolean isImportantStatusChange(ApplicationStatus status) {
        return status == ApplicationStatus.INTERVIEW_SCHEDULED ||
               status == ApplicationStatus.OFFERED ||
               status == ApplicationStatus.HIRED ||
               status == ApplicationStatus.REJECTED;
    }

    private String getStatusDisplayName(ApplicationStatus status) {
        return switch (status) {
            case SUBMITTED -> "Application Submitted";
            case SCREENING -> "Under Review";
            case INTERVIEW_SCHEDULED -> "Interview Scheduled";
            case INTERVIEW_COMPLETED -> "Interview Completed";
            case REFERENCE_CHECK -> "Reference Check";
            case OFFER_PENDING -> "Offer Pending";
            case OFFERED -> "Offer Extended";
            case OFFER_ACCEPTED -> "Offer Accepted";
            case OFFER_DECLINED -> "Offer Declined";
            case HIRED -> "Hired";
            case REJECTED -> "Not Selected";
            case WITHDRAWN -> "Withdrawn";
        };
    }
}
