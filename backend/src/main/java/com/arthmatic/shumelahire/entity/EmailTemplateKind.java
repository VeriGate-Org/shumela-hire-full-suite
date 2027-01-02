package com.arthmatic.shumelahire.entity;

/**
 * Which distinct email an {@link EmailTemplate} revision is for.
 *
 * <p>Deliberately its own enum, not a reuse of {@link NotificationType} — several
 * {@code NotificationType} values are already shared across multiple call sites with genuinely
 * different subject/body/channel depending on which method triggered them (for example
 * {@code PIPELINE_STAGE_CHANGED} covers both an in-app-only generic notification and the
 * status-change email below, and {@code APPROVAL_REQUIRED}/{@code GRANTED}/{@code DENIED} cover
 * both a generic in-app-only path and the shortlist-specific emails). One kind per distinct email
 * keeps each template's clause set unambiguous.
 *
 * <p>{@link #APPLICATION_STATUS_CHANGED} is the one with real branching today: the current
 * {@code NotificationService} subject switch and body switch are not symmetric (the subject
 * branches on more {@code ApplicationStatus} values than the body does), so this kind's template
 * needs its own count of conditional SUBJECT clauses and a different count of conditional
 * PARAGRAPH clauses, each falling back to a default clause for everything else.
 */
public enum EmailTemplateKind {
    APPLICATION_SUBMITTED,
    APPLICATION_STATUS_CHANGED,
    APPLICATION_WITHDRAWN,
    APPLICATION_SHORTLISTED,
    APPLICATION_REJECTED,
    CONSENT_FORM_SENT,
    INTERVIEW_SCHEDULED,
    INTERVIEW_RESCHEDULED,
    INTERVIEW_CANCELLED,
    INTERVIEW_COMPLETED,
    INTERVIEW_POSTPONED,
    INTERVIEW_NO_SHOW,
    OFFER_EXTENDED,
    OFFER_WITHDRAWN,
    TALENT_POOL_RETENTION_EXPIRING,
    SHORTLIST_APPROVAL_REQUIRED,
    SHORTLIST_APPROVAL_APPROVED,
    SHORTLIST_APPROVAL_REJECTED,
    REFERENCE_CHECK_REQUEST,
    REFERENCE_CHECK_REMINDER,
    SCHEDULED_REPORT_READY,
    AGENCY_SOURCING_REQUEST
}
