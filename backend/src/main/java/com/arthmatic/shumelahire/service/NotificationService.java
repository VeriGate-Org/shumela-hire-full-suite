package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.*;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.NotificationDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import com.arthmatic.shumelahire.service.email.EmailBrandKit;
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

    @Value("${notification.email.enabled:true}")
    private boolean emailEnabled;

    @Value("${notification.sqs.enabled:false}")
    private boolean sqsEnabled;

    @Value("${notification.sqs.queue-url:}")
    private String sqsQueueUrl;

    @Value("${APP_URL:}")
    private String appUrl;

    @Async
    public void notifyApplicationSubmitted(Application application) {
        logger.info("Sending application submitted notification for application {}", application.getId());

        String subject = "Application Submitted Successfully";
        String message = String.format(
            "Dear %s,\n\n" +
            "Your application for the position '%s' has been submitted successfully.\n\n" +
            "Application Details:\n" +
            "- Position: %s\n" +
            "- Department: %s\n" +
            "- Application ID: %s\n" +
            "- Submitted: %s\n\n" +
            "We will review your application and contact you regarding the next steps.\n\n" +
            "Thank you for your interest in joining our organization.",
            candidateNameOf(application),
            application.getJobTitle(),
            application.getJobTitle(),
            application.getDepartment(),
            application.getId(),
            application.getSubmittedAt()
        );

        sendNotification(application.getApplicant().getId(), subject, message,
                        NotificationChannel.EMAIL, "APPLICATION_SUBMITTED");
    }

    @Async
    public void notifyStatusChange(Application application, ApplicationStatus previousStatus) {
        logger.info("Sending status change notification for application {} from {} to {}",
                   application.getId(), previousStatus, application.getStatus());

        String subject = getStatusChangeSubject(application.getStatus());
        String message = getStatusChangeMessage(application, previousStatus);

        sendNotification(application.getApplicant().getId(), subject, message,
                        NotificationChannel.EMAIL, "STATUS_CHANGE");
    }

    @Async
    public void notifyInterviewScheduled(Interview interview) {
        Application app = interview.getApplication();
        String subject = "Interview Scheduled";
        String roundLabel = interview.getRound().getDisplayName().toLowerCase();
        String message = String.format(
            "Dear %s,\n\nYour %s for the position '%s' has been scheduled.\n\n" +
            "Date: %s\n\nBest regards,\nHR Team",
            candidateNameOf(app), roundLabel, app.getJobTitle(),
            interview.getScheduledAt());
        String emailHtml = new EmailBrandKit(appUrl).render(
            "Interview scheduled",
            "Your interview is confirmed",
            EmailBrandKit.paragraphOf("Dear ", EmailBrandKit.bold(candidateNameOf(app)), ",")
                + EmailBrandKit.paragraphOf("Your " + roundLabel + " for the position ",
                    EmailBrandKit.bold(app.getJobTitle()), " has been scheduled.")
                + EmailBrandKit.detailsBox(EmailBrandKit.rows("Date", String.valueOf(interview.getScheduledAt())))
                + EmailBrandKit.signOff());
        sendNotificationDirect(app.getApplicant().getId(), subject, message,
            NotificationType.INTERVIEW_SCHEDULED, NotificationPriority.HIGH, emailHtml);
    }

    @Async
    public void notifyApplicationWithdrawn(Application application) {
        logger.info("Sending withdrawal notification for application {}", application.getId());

        String subject = "Application Withdrawn";
        String message = String.format(
            "Dear %s,\n\n" +
            "Your application for the position '%s' has been withdrawn as requested.\n\n" +
            "Application Details:\n" +
            "- Position: %s\n" +
            "- Application ID: %s\n" +
            "- Withdrawal Date: %s\n" +
            "- Reason: %s\n\n" +
            "You are welcome to apply for other positions or reapply for this position in the future.\n\n" +
            "Thank you for your interest in our organization.",
            candidateNameOf(application),
            application.getJobTitle(),
            application.getJobTitle(),
            application.getId(),
            application.getWithdrawnAt(),
            application.getWithdrawalReason()
        );

        sendNotification(application.getApplicant().getId(), subject, message,
                        NotificationChannel.EMAIL, "APPLICATION_WITHDRAWN");
    }

    @Async
    public void notifyApplicationShortlisted(Application application) {
        logger.info("Sending shortlist notification for application {}", application.getId());

        String subject = "Congratulations! You've Been Shortlisted";
        String message = String.format(
            "Dear %s,\n\n" +
            "Congratulations! We are pleased to inform you that your application for the position '%s' has been shortlisted.\n\n" +
            "Application Details:\n" +
            "- Position: %s\n" +
            "- Department: %s\n" +
            "- Application ID: %s\n\n" +
            "We will be in touch soon regarding the next steps in our selection process.\n\n" +
            "Thank you for your continued interest in our organization.",
            candidateNameOf(application),
            application.getJobTitle(),
            application.getJobTitle(),
            application.getDepartment(),
            application.getId()
        );

        sendNotification(application.getApplicant().getId(), subject, message,
                        NotificationChannel.EMAIL, "APPLICATION_SHORTLISTED");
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

        String subject = "A consent form needs your attention";
        String message = String.format(
            "Dear %s,\n\n" +
            "We have sent you a consent form (%s) that needs your signature as part of your " +
            "application for '%s'.\n\n" +
            "Please check your email for a message from our document-signing partner with a " +
            "link to review and sign it.",
            candidateNameOf(application),
            consent.getConsentType().getDisplayName(),
            application.getJobTitle()
        );

        sendNotification(application.getApplicant().getId(), subject, message,
                        NotificationChannel.EMAIL, "CONSENT_FORM_SENT");
    }

    // --- Interview notifications ---

    @Async
    public void notifyInterviewRescheduled(Interview interview) {
        Application app = interview.getApplication();
        String subject = "Interview Rescheduled";
        String message = String.format(
            "Dear %s,\n\nYour interview for the position '%s' has been rescheduled.\n\n" +
            "New Date: %s\nReason: %s",
            candidateNameOf(app), app.getJobTitle(),
            interview.getScheduledAt(), interview.getRescheduleReason());
        sendNotificationDirect(app.getApplicant().getId(), subject, message,
            NotificationType.INTERVIEW_RESCHEDULED, NotificationPriority.HIGH);
    }

    @Async
    public void notifyInterviewCancelled(Interview interview) {
        Application app = interview.getApplication();
        String subject = "Interview Cancelled";
        String message = String.format(
            "Dear %s,\n\nWe regret to inform you that your interview for the position '%s' has been cancelled.\n\n" +
            "Reason: %s\n\nWe will be in touch regarding next steps.",
            candidateNameOf(app), app.getJobTitle(),
            interview.getCancellationReason());
        sendNotificationDirect(app.getApplicant().getId(), subject, message,
            NotificationType.INTERVIEW_CANCELLED, NotificationPriority.HIGH);
    }

    @Async
    public void notifyInterviewCompleted(Interview interview) {
        Application app = interview.getApplication();
        String subject = "Interview Completed";
        String message = String.format(
            "Dear %s,\n\nThank you for completing your interview for the position '%s'.\n\n" +
            "We are reviewing all candidates and will be in touch soon.",
            candidateNameOf(app), app.getJobTitle());
        sendNotificationDirect(app.getApplicant().getId(), subject, message,
            NotificationType.INTERVIEW_COMPLETED, NotificationPriority.MEDIUM);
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
            String message = String.format(
                "Dear %s,\n\nOur records show that you did not attend your interview for the position "
                + "'%s'%s.\n\nNo decision has been made about your application. If you were unable to "
                + "attend, or if you think this has been recorded in error, please reply to this "
                + "message or contact the recruitment team so we can update your record.\n\n"
                + "Best regards,\nHR Team",
                candidateNameOf(app), role, when);
            sendNotificationDirect(app.getApplicant().getId(), "Your interview attendance", message,
                NotificationType.INTERVIEW_NO_SHOW, NotificationPriority.HIGH);
        }
    }

    public void notifyInterviewPostponed(Interview interview, String reason) {
        Application app = interview.getApplication();
        String subject = "Interview Postponed";
        String message = String.format(
            "Dear %s,\n\nYour interview for the position '%s' has been postponed.\n\n" +
            "Reason: %s\n\nWe will be in touch with a new date.",
            candidateNameOf(app), app == null ? "the position" : app.getJobTitle(),
            reason == null || reason.isBlank() ? "Not stated" : reason);
        sendNotificationDirect(app.getApplicant().getId(), subject, message,
            NotificationType.INTERVIEW_POSTPONED, NotificationPriority.HIGH);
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
        String subject = "Job Offer Extended";
        String message = String.format(
            "Dear %s,\n\nCongratulations! We are pleased to extend an offer for the position '%s' in the %s department.\n\n" +
            "Please review the offer details and let us know your decision.\n\nBest regards,\nHR Team",
            candidateNameOf(app), offer.getJobTitle(), offer.getDepartment());
        String emailHtml = new EmailBrandKit(appUrl).render(
            "Offer extended",
            "Congratulations — we have an offer for you",
            EmailBrandKit.paragraphOf("Dear ", EmailBrandKit.bold(candidateNameOf(app)), ",")
                + EmailBrandKit.paragraph("We are pleased to extend an offer for the position below. "
                    + "Please review the offer details and let us know your decision.")
                + EmailBrandKit.detailsBox(EmailBrandKit.rows(
                    "Position", offer.getJobTitle(),
                    "Department", offer.getDepartment()))
                + EmailBrandKit.signOff());
        sendNotificationDirect(recipientId, subject, message,
            NotificationType.OFFER_EXTENDED, NotificationPriority.HIGH, emailHtml);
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
        String subject = "Offer Update";
        String message = String.format(
            "Dear %s,\n\nWe regret to inform you that the offer for the position '%s' has been withdrawn.\n\n" +
            "We appreciate your interest and wish you the best.",
            candidateNameOf(app), offer.getJobTitle());
        sendNotificationDirect(recipientId, subject, message,
            NotificationType.OFFER_WITHDRAWN, NotificationPriority.HIGH);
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
        String message = String.format("%s's shortlist for %s needs your approval.", candidateName, jobTitle);
        sendInternalNotification(hiringManagerId, "Shortlist Approval Required", message,
            NotificationType.APPROVAL_REQUIRED, NotificationPriority.HIGH);
        sendStaffEmail(hiringManagerId, "Shortlist Approval Required", message);
    }

    /** Back to whoever made the original shortlist call, once the Hiring Manager approves it. */
    @Async
    public void notifyShortlistApproved(String recipientId, String candidateName, String jobTitle) {
        String message = String.format(
            "Your shortlist decision for %s (%s) has been approved by the Hiring Manager.",
            candidateName, jobTitle);
        sendInternalNotification(recipientId, "Shortlist Approved", message,
            NotificationType.APPROVAL_GRANTED, NotificationPriority.MEDIUM);
        sendStaffEmail(recipientId, "Shortlist Approved", message);
    }

    /** Back to whoever made the original shortlist call, once the Hiring Manager rejects it. */
    @Async
    public void notifyShortlistRejected(String recipientId, String candidateName, String jobTitle, String reason) {
        String message = String.format(
            "Your shortlist decision for %s (%s) was rejected by the Hiring Manager and the "
                + "candidate has been removed from the shortlist. Reason: %s",
            candidateName, jobTitle, reason != null && !reason.isBlank() ? reason : "Not specified");
        sendInternalNotification(recipientId, "Shortlist Rejected", message,
            NotificationType.APPROVAL_DENIED, NotificationPriority.HIGH);
        sendStaffEmail(recipientId, "Shortlist Rejected", message);
    }

    /**
     * Email for an internal user by id, resolved through {@link UserDataRepository} rather than a
     * passed-in address — every other email in this class goes to a candidate whose email the
     * caller already had off an {@code Applicant}; a Hiring Manager or Recruiter is reached by
     * user id instead, so this is the one lookup specific to staff recipients.
     */
    private void sendStaffEmail(String userId, String subject, String message) {
        if (userId == null) return;
        userRepository.findById(userId).ifPresent(user -> {
            if (user.getEmail() != null && !user.getEmail().isBlank()) {
                sendEmail(user.getEmail(), subject, message);
            }
        });
    }

    // --- Pipeline notifications ---

    @Async
    public void notifyApplicationRejected(Application application) {
        String subject = "Application Status Update";
        String message = String.format(
            "Dear %s,\n\nThank you for your interest in the position '%s'.\n\n" +
            "After careful consideration, we have decided to move forward with other candidates.\n\n" +
            "We encourage you to apply for other opportunities with us.",
            candidateNameOf(application), application.getJobTitle());
        sendNotificationDirect(application.getApplicant().getId(), subject, message,
            NotificationType.APPLICATION_REJECTED, NotificationPriority.HIGH);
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
                                        NotificationType type, NotificationPriority priority) {
        sendNotificationDirect(applicantId, subject, message, type, priority, null);
    }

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
                    sent = sendEmail(applicant.getEmail(), subject, message, emailHtmlOverride);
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

        String subject = "Your details are due to be removed from our talent pool";
        String message = String.format(
            "Dear %s,\n\n" +
            "You are currently on our talent pool '%s', which means we may contact you about "
                + "future opportunities that match your background.\n\n" +
            "We only keep candidate details for as long as we have a reason to. Your entry has now "
                + "reached that point, so unless we hear from you we will delete it in %d days.\n\n" +
            "If you would like to stay on the pool, reply to this message and we will keep your "
                + "details on file.\n\n" +
            "If you would rather be removed, you do not need to do anything.\n\n" +
            "Kind regards,\n" +
            "HR Team",
            entry.getApplicant().getName() != null ? entry.getApplicant().getName() : "Candidate",
            poolName,
            noticeDays
        );

        String candidateName = entry.getApplicant().getName() != null ? entry.getApplicant().getName() : "Candidate";
        String emailHtml = new EmailBrandKit(appUrl).render(
            "Data retention notice",
            "Your talent pool entry is about to expire",
            EmailBrandKit.paragraphOf("Dear ", EmailBrandKit.bold(candidateName), ",")
                + EmailBrandKit.paragraphOf("You are currently on our talent pool ", EmailBrandKit.bold(poolName),
                    ", which means we may contact you about future opportunities that match your background.")
                + EmailBrandKit.paragraph("We only keep candidate details for as long as we have a reason to. "
                    + "Your entry has now reached that point, so unless we hear from you we will delete it in "
                    + noticeDays + " days.")
                + EmailBrandKit.paragraph("If you would like to stay on the pool, reply to this message and we "
                    + "will keep your details on file. If you would rather be removed, you do not need to do anything.")
                + EmailBrandKit.signOff());

        sendNotification(entry.getApplicant().getId(), subject, message,
                        NotificationChannel.EMAIL, "TALENT_POOL_RETENTION_EXPIRING", emailHtml);
    }

    private void sendNotification(String applicantId, String subject, String message,
                                 NotificationChannel channel, String eventType) {
        sendNotification(applicantId, subject, message, channel, eventType, null);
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
                            sent = sendEmail(applicant.getEmail(), subject, message, emailHtmlOverride);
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

    private boolean sendEmail(String email, String subject, String plainMessage) {
        return sendEmail(email, subject, plainMessage, null);
    }

    /**
     * {@code emailHtmlOverride}, when given, is sent as-is instead of the generic {@link
     * EmailBrandKit#fromPlainText} conversion of {@code plainMessage} — for the handful of
     * composers that build a real bespoke branded layout instead of an auto-converted one.
     * {@code plainMessage} is unaffected either way; it is what the in-app notification center
     * and the SQS payload keep showing, since {@code GET /api/notifications} returns both EMAIL
     * and IN_APP rows through the same field.
     */
    private boolean sendEmail(String email, String subject, String plainMessage, String emailHtmlOverride) {
        if (!emailEnabled) {
            logger.info("Email sending is disabled - would send to {}: {}", email, subject);
            return true;
        }
        String html = emailHtmlOverride != null ? emailHtmlOverride : brandEmailBody(subject, plainMessage);
        return emailService.sendEmail(email, subject, html);
    }

    private String brandEmailBody(String title, String plainTextMessage) {
        EmailBrandKit kit = new EmailBrandKit(appUrl);
        String body = EmailBrandKit.fromPlainText(plainTextMessage) + EmailBrandKit.signOff();
        return kit.render(null, title, body);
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

    private String getStatusChangeSubject(ApplicationStatus status) {
        return switch (status) {
            case SCREENING -> "Application Under Review";
            case INTERVIEW_SCHEDULED -> "Interview Scheduled";
            case INTERVIEW_COMPLETED -> "Interview Completed";
            case REFERENCE_CHECK -> "Reference Check in Progress";
            case OFFER_PENDING, OFFERED -> "Job Offer Extended";
            case OFFER_ACCEPTED -> "Offer Accepted - Welcome Aboard!";
            case OFFER_DECLINED -> "Offer Declined";
            case HIRED -> "Welcome to the Team!";
            case REJECTED -> "Application Status Update";
            default -> "Application Status Update";
        };
    }

    private String getStatusChangeMessage(Application application, ApplicationStatus previousStatus) {
        String applicantName = candidateNameOf(application);
        String jobTitle = application.getJobTitle();
        String currentStatus = getStatusDisplayName(application.getStatus());

        return switch (application.getStatus()) {
            case SCREENING -> String.format(
                "Dear %s,\n\nYour application for '%s' is now under review by our hiring team.\n\n" +
                "We will contact you soon with the next steps.",
                applicantName, jobTitle);
            case INTERVIEW_SCHEDULED -> String.format(
                "Dear %s,\n\nGreat news! We would like to invite you for an interview for the position '%s'.\n\n" +
                "We will send you the interview details separately.",
                applicantName, jobTitle);
            case INTERVIEW_COMPLETED -> String.format(
                "Dear %s,\n\nThank you for taking the time to interview for the position '%s'.\n\n" +
                "We are currently reviewing all candidates and will be in touch soon.",
                applicantName, jobTitle);
            case OFFER_PENDING, OFFERED -> String.format(
                "Dear %s,\n\nCongratulations! We are pleased to extend an offer for the position '%s'.\n\n" +
                "Please review the offer details and let us know your decision.",
                applicantName, jobTitle);
            case HIRED -> String.format(
                "Dear %s,\n\nWelcome to the team! We are excited to have you join us in the role of '%s'.\n\n" +
                "We will send you onboarding information separately.",
                applicantName, jobTitle);
            case REJECTED -> String.format(
                "Dear %s,\n\nThank you for your interest in the position '%s'.\n\n" +
                "After careful consideration, we have decided to move forward with other candidates.\n\n" +
                "We encourage you to apply for other opportunities with us.",
                applicantName, jobTitle);
            default -> String.format(
                "Dear %s,\n\nYour application for '%s' has been updated.\n\n" +
                "Current Status: %s",
                applicantName, jobTitle, currentStatus);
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
