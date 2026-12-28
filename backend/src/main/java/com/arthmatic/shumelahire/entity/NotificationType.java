package com.arthmatic.shumelahire.entity;

/**
 * Register #129 (PR B): {@code description}, {@code icon} and {@code cssClass} were deleted
 * outright — a full-codebase check confirmed zero other callers beyond {@code Notification}'s own
 * now-also-deleted {@code getTypeCssClass()}/{@code getTypeIcon()} delegating methods, and no
 * frontend "notification types reference" screen exists. The real tone/colour a notification
 * renders with comes from {@code src/components/chrome/notifications.ts}'s own {@code toneFor()}.
 */
public enum NotificationType {
    // Application notifications
    APPLICATION_SUBMITTED("Application Submitted", "APPLICATION"),
    APPLICATION_VIEWED("Application Viewed", "APPLICATION"),
    APPLICATION_APPROVED("Application Approved", "APPLICATION"),
    APPLICATION_REJECTED("Application Rejected", "APPLICATION"),
    APPLICATION_WITHDRAWN("Application Withdrawn", "APPLICATION"),

    // Interview notifications
    INTERVIEW_SCHEDULED("Interview Scheduled", "INTERVIEW"),
    INTERVIEW_RESCHEDULED("Interview Rescheduled", "INTERVIEW"),
    INTERVIEW_CANCELLED("Interview Cancelled", "INTERVIEW"),
    INTERVIEW_REMINDER("Interview Reminder", "INTERVIEW"),
    INTERVIEW_COMPLETED("Interview Completed", "INTERVIEW"),
    INTERVIEW_FEEDBACK_REQUESTED("Feedback Requested", "INTERVIEW"),
    INTERVIEW_FEEDBACK_OVERDUE("Interview Feedback Overdue", "INTERVIEW"),
    INTERVIEW_POSTPONED("Interview Postponed", "INTERVIEW"),
    // Register #131: goes to whoever booked the interview, never to the candidate — see
    // NotificationService.notifyInterviewNoShow for why.
    INTERVIEW_NO_SHOW("Candidate Did Not Attend", "INTERVIEW"),
    INTERVIEW_RESCHEDULE_REQUESTED("Reschedule Requested", "INTERVIEW"),
    INTERVIEW_RESCHEDULE_DECIDED("Reschedule Request Decided", "INTERVIEW"),

    // Offer notifications
    OFFER_EXTENDED("Offer Extended", "OFFER"),
    OFFER_ACCEPTED("Offer Accepted", "OFFER"),
    OFFER_DECLINED("Offer Declined", "OFFER"),
    OFFER_NEGOTIATION("Offer Negotiation", "OFFER"),
    OFFER_EXPIRED("Offer Expired", "OFFER"),
    OFFER_WITHDRAWN("Offer Withdrawn", "OFFER"),

    // Job posting notifications
    JOB_PUBLISHED("Job Published", "JOB_POSTING"),
    JOB_UPDATED("Job Updated", "JOB_POSTING"),
    JOB_CLOSED("Job Closed", "JOB_POSTING"),
    JOB_EXPIRED("Job Expired", "JOB_POSTING"),

    // System notifications
    SYSTEM_MAINTENANCE("System Maintenance", "SYSTEM"),
    SYSTEM_UPDATE("System Update", "SYSTEM"),
    SYSTEM_ALERT("System Alert", "SYSTEM"),

    // Requisition notifications
    REQUISITION_ESCALATED("Requisition Escalated", "REQUISITION"),
    REQUISITION_KPI_WARNING("Time-to-Hire Warning", "REQUISITION"),
    PREFERRED_CANDIDATE_MARKED("Preferred Candidate Marked", "REQUISITION"),
    SIGNOFF_DECISION_NEEDED("Sign-off Decision Needed", "REQUISITION"),

    // Pipeline notifications
    PIPELINE_STAGE_CHANGED("Stage Changed", "PIPELINE"),
    PIPELINE_STALLED("Pipeline Stalled", "PIPELINE"),

    // Communication notifications
    MESSAGE_RECEIVED("Message Received", "MESSAGE"),
    DOCUMENT_SHARED("Document Shared", "DOCUMENT"),

    // Candidate consent notifications
    CONSENT_FORM_SENT("Consent Form Sent", "CONSENT"),

    // Reference check notifications
    REFERENCE_CHECK_NO_RESPONSE("Reference Check Awaiting Response", "REFERENCE_CHECK"),

    // Task and reminder notifications
    TASK_ASSIGNED("Task Assigned", "TASK"),
    TASK_DUE("Task Due", "TASK"),
    REMINDER("Reminder", "REMINDER"),

    // Analytics and reporting
    REPORT_READY("Report Ready", "REPORT"),
    ANALYTICS_ALERT("Analytics Alert", "ANALYTICS"),

    // Approval workflow
    APPROVAL_REQUIRED("Approval Required", "APPROVAL"),
    APPROVAL_GRANTED("Approval Granted", "APPROVAL"),
    APPROVAL_DENIED("Approval Denied", "APPROVAL");

    private final String displayName;
    private final String category;

    NotificationType(String displayName, String category) {
        this.displayName = displayName;
        this.category = category;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getCategory() {
        return category;
    }

    public boolean isApplicationRelated() {
        return category.equals("APPLICATION");
    }

    public boolean isInterviewRelated() {
        return category.equals("INTERVIEW");
    }

    public boolean isOfferRelated() {
        return category.equals("OFFER");
    }

    public boolean isJobPostingRelated() {
        return category.equals("JOB_POSTING");
    }

    public boolean isSystemRelated() {
        return category.equals("SYSTEM");
    }

    public boolean isConsentRelated() {
        return category.equals("CONSENT");
    }

    public boolean isUrgent() {
        return this == INTERVIEW_REMINDER || this == OFFER_EXPIRED ||
               this == SYSTEM_ALERT || this == TASK_DUE || this == REQUISITION_ESCALATED ||
               this == REQUISITION_KPI_WARNING || this == INTERVIEW_FEEDBACK_OVERDUE;
    }

    public boolean requiresAction() {
        return this == APPROVAL_REQUIRED || this == INTERVIEW_FEEDBACK_REQUESTED ||
               this == TASK_ASSIGNED || this == OFFER_NEGOTIATION || this == CONSENT_FORM_SENT ||
               this == PREFERRED_CANDIDATE_MARKED || this == SIGNOFF_DECISION_NEEDED;
    }

    public static NotificationType[] getByCategory(String category) {
        return java.util.Arrays.stream(values())
                .filter(type -> type.getCategory().equals(category))
                .toArray(NotificationType[]::new);
    }

    public static NotificationType[] getUrgentTypes() {
        return java.util.Arrays.stream(values())
                .filter(NotificationType::isUrgent)
                .toArray(NotificationType[]::new);
    }

    public static NotificationType[] getActionRequiredTypes() {
        return java.util.Arrays.stream(values())
                .filter(NotificationType::requiresAction)
                .toArray(NotificationType[]::new);
    }
}
