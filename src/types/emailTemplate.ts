/**
 * Mirrors the backend's EmailTemplate/EmailClause/EmailClauseType/EmailDetailRow entities
 * (register #141) and the EmailTemplateController's preview request/response shapes.
 */

export type EmailClauseType = 'SUBJECT' | 'PARAGRAPH' | 'DETAILS_BOX' | 'CTA_BUTTON';

export const EMAIL_CLAUSE_TYPES: EmailClauseType[] = ['SUBJECT', 'PARAGRAPH', 'DETAILS_BOX', 'CTA_BUTTON'];

export const EMAIL_CLAUSE_TYPE_LABELS: Record<EmailClauseType, string> = {
  SUBJECT: 'Subject',
  PARAGRAPH: 'Paragraph',
  DETAILS_BOX: 'Details box',
  CTA_BUTTON: 'CTA button',
};

/** One of the 22 distinct emails ShumelaHire sends — fixed, not user-created (see
 *  EmailTemplateKind.java for why this isn't a reuse of NotificationType). */
export type EmailTemplateKind =
  | 'APPLICATION_SUBMITTED'
  | 'APPLICATION_STATUS_CHANGED'
  | 'APPLICATION_WITHDRAWN'
  | 'APPLICATION_SHORTLISTED'
  | 'APPLICATION_REJECTED'
  | 'CONSENT_FORM_SENT'
  | 'INTERVIEW_SCHEDULED'
  | 'INTERVIEW_RESCHEDULED'
  | 'INTERVIEW_CANCELLED'
  | 'INTERVIEW_COMPLETED'
  | 'INTERVIEW_POSTPONED'
  | 'INTERVIEW_NO_SHOW'
  | 'OFFER_EXTENDED'
  | 'OFFER_WITHDRAWN'
  | 'TALENT_POOL_RETENTION_EXPIRING'
  | 'SHORTLIST_APPROVAL_REQUIRED'
  | 'SHORTLIST_APPROVAL_APPROVED'
  | 'SHORTLIST_APPROVAL_REJECTED'
  | 'REFERENCE_CHECK_REQUEST'
  | 'REFERENCE_CHECK_REMINDER'
  | 'SCHEDULED_REPORT_READY'
  | 'AGENCY_SOURCING_REQUEST';

/** Every kind, in the order shown on the List screen. */
export const EMAIL_TEMPLATE_KINDS: EmailTemplateKind[] = [
  'APPLICATION_SUBMITTED',
  'APPLICATION_STATUS_CHANGED',
  'APPLICATION_SHORTLISTED',
  'APPLICATION_REJECTED',
  'APPLICATION_WITHDRAWN',
  'CONSENT_FORM_SENT',
  'INTERVIEW_SCHEDULED',
  'INTERVIEW_RESCHEDULED',
  'INTERVIEW_CANCELLED',
  'INTERVIEW_COMPLETED',
  'INTERVIEW_POSTPONED',
  'INTERVIEW_NO_SHOW',
  'OFFER_EXTENDED',
  'OFFER_WITHDRAWN',
  'TALENT_POOL_RETENTION_EXPIRING',
  'SHORTLIST_APPROVAL_REQUIRED',
  'SHORTLIST_APPROVAL_APPROVED',
  'SHORTLIST_APPROVAL_REJECTED',
  'REFERENCE_CHECK_REQUEST',
  'REFERENCE_CHECK_REMINDER',
  'SCHEDULED_REPORT_READY',
  'AGENCY_SOURCING_REQUEST',
];

export const EMAIL_TEMPLATE_KIND_LABELS: Record<EmailTemplateKind, string> = {
  APPLICATION_SUBMITTED: 'Application submitted',
  APPLICATION_STATUS_CHANGED: 'Application status changed',
  APPLICATION_WITHDRAWN: 'Application withdrawn',
  APPLICATION_SHORTLISTED: 'Application shortlisted',
  APPLICATION_REJECTED: 'Application rejected',
  CONSENT_FORM_SENT: 'Consent form sent',
  INTERVIEW_SCHEDULED: 'Interview scheduled',
  INTERVIEW_RESCHEDULED: 'Interview rescheduled',
  INTERVIEW_CANCELLED: 'Interview cancelled',
  INTERVIEW_COMPLETED: 'Interview completed',
  INTERVIEW_POSTPONED: 'Interview postponed',
  INTERVIEW_NO_SHOW: 'Interview no-show',
  OFFER_EXTENDED: 'Offer extended',
  OFFER_WITHDRAWN: 'Offer withdrawn',
  TALENT_POOL_RETENTION_EXPIRING: 'Talent pool retention expiring',
  SHORTLIST_APPROVAL_REQUIRED: 'Shortlist approval required',
  SHORTLIST_APPROVAL_APPROVED: 'Shortlist approval approved',
  SHORTLIST_APPROVAL_REJECTED: 'Shortlist approval rejected',
  REFERENCE_CHECK_REQUEST: 'Reference check — request',
  REFERENCE_CHECK_REMINDER: 'Reference check — reminder',
  SCHEDULED_REPORT_READY: 'Scheduled report ready',
  AGENCY_SOURCING_REQUEST: 'Agency sourcing request',
};

/**
 * Every merge field each kind's default template actually uses, extracted from the real
 * classpath JSON resources (PR A3) rather than guessed — so the editor's "Merge fields" panel
 * and the preview screen's sample data can never drift from what a real send resolves.
 */
export const EMAIL_TEMPLATE_FIELDS: Record<EmailTemplateKind, string[]> = {
  APPLICATION_SUBMITTED: ['candidateName', 'jobTitle', 'department', 'applicationId', 'submittedAt'],
  APPLICATION_STATUS_CHANGED: ['candidateName', 'jobTitle', 'statusDisplayName'],
  APPLICATION_WITHDRAWN: ['candidateName', 'jobTitle', 'applicationId', 'withdrawnAt', 'withdrawalReason'],
  APPLICATION_SHORTLISTED: ['candidateName', 'jobTitle', 'department', 'applicationId'],
  APPLICATION_REJECTED: ['candidateName', 'jobTitle'],
  CONSENT_FORM_SENT: ['candidateName', 'jobTitle', 'consentType'],
  INTERVIEW_SCHEDULED: ['candidateName', 'jobTitle', 'interviewDate', 'interviewRound'],
  INTERVIEW_RESCHEDULED: ['candidateName', 'jobTitle', 'interviewDate', 'rescheduleReason'],
  INTERVIEW_CANCELLED: ['candidateName', 'jobTitle', 'cancellationReason'],
  INTERVIEW_COMPLETED: ['candidateName', 'jobTitle'],
  INTERVIEW_POSTPONED: ['candidateName', 'jobTitle', 'postponeReason'],
  INTERVIEW_NO_SHOW: ['candidateName', 'jobTitle', 'noShowWhen'],
  OFFER_EXTENDED: ['candidateName', 'jobTitle', 'department'],
  OFFER_WITHDRAWN: ['candidateName', 'jobTitle'],
  TALENT_POOL_RETENTION_EXPIRING: ['candidateName', 'poolName', 'noticeDays'],
  SHORTLIST_APPROVAL_REQUIRED: ['candidateName', 'jobTitle'],
  SHORTLIST_APPROVAL_APPROVED: ['candidateName', 'jobTitle'],
  SHORTLIST_APPROVAL_REJECTED: ['candidateName', 'jobTitle', 'reason'],
  REFERENCE_CHECK_REQUEST: ['refereeName', 'candidateName', 'jobTitle', 'tokenValidityDays', 'referenceLink'],
  REFERENCE_CHECK_REMINDER: ['refereeName', 'candidateName', 'roleClause', 'referenceLink'],
  SCHEDULED_REPORT_READY: ['reportName', 'frequency', 'reportLink'],
  AGENCY_SOURCING_REQUEST: ['agencyContactPerson', 'agencyName', 'jobTitle', 'department', 'additionalMessage'],
};

/**
 * The only two kinds with real conditional branching today (register #141's scoping found the
 * subject/body asymmetry on APPLICATION_STATUS_CHANGED, and the "link might not exist" case on
 * SCHEDULED_REPORT_READY). Every other kind's clauses are all unconditional.
 */
export const EMAIL_TEMPLATE_CONDITION_KEYS: Partial<Record<EmailTemplateKind, { key: string; label: string }[]>> = {
  APPLICATION_STATUS_CHANGED: [
    { key: 'STATUS_SCREENING', label: 'Screening' },
    { key: 'STATUS_INTERVIEW_SCHEDULED', label: 'Interview scheduled' },
    { key: 'STATUS_INTERVIEW_COMPLETED', label: 'Interview completed' },
    { key: 'STATUS_REFERENCE_CHECK', label: 'Reference check' },
    { key: 'STATUS_OFFER_PENDING_OR_OFFERED', label: 'Offer pending / offered' },
    { key: 'STATUS_OFFER_ACCEPTED', label: 'Offer accepted' },
    { key: 'STATUS_OFFER_DECLINED', label: 'Offer declined' },
    { key: 'STATUS_HIRED', label: 'Hired' },
    { key: 'STATUS_REJECTED', label: 'Rejected' },
  ],
  SCHEDULED_REPORT_READY: [
    { key: 'HAS_REPORT_LINK', label: 'A report link could be built' },
  ],
};

/** Sample value per field, for the preview screen when no real record is picked. */
export const EMAIL_TEMPLATE_SAMPLE_VALUES: Record<string, string> = {
  candidateName: 'Thuli Nkosi',
  jobTitle: 'Senior Data Analyst',
  department: 'Finance',
  applicationId: 'app-8841',
  submittedAt: '2 Jan 2027',
  statusDisplayName: 'Interview Scheduled',
  withdrawnAt: '2 Jan 2027',
  withdrawalReason: 'Accepted another offer',
  consentType: 'POPIA processing consent',
  interviewDate: '14 Jan 2027, 10:00',
  interviewRound: 'Panel interview',
  rescheduleReason: "Panel member's availability changed",
  cancellationReason: 'Role placed on hold',
  postponeReason: 'Candidate requested more time',
  noShowWhen: '14 Jan 2027, 10:00',
  poolName: 'Data & Analytics talent pool',
  noticeDays: '30',
  reason: "Doesn't meet the minimum requirement",
  refereeName: 'Naledi Mokoena',
  tokenValidityDays: '14',
  referenceLink: 'https://idc.shumelahire.co.za/reference-check/abc123',
  roleClause: ' for their application for the role of Senior Data Analyst',
  reportName: 'Time to hire',
  frequency: 'Weekly',
  reportLink: 'https://idc.shumelahire.co.za/reports',
  agencyContactPerson: 'Lebo Dube',
  agencyName: 'Talent Partners',
  additionalMessage: 'Looking for a CFA-qualified candidate.',
};

export interface EmailDetailRow {
  label: string;
  valueTemplate: string;
}

export interface EmailClause {
  clauseType: EmailClauseType;
  heading?: string | null;
  bodyTemplate?: string | null;
  linkTemplate?: string | null;
  rows: EmailDetailRow[];
  sortOrder: number;
  conditional: boolean;
  conditionKey?: string | null;
}

export interface EmailTemplate {
  id?: string;
  kind: EmailTemplateKind;
  versionNumber?: number;
  effectiveFrom?: string | null;
  isActive: boolean;
  clauses: EmailClause[];
  createdBy?: string;
  createdAt?: string;
}

export interface ClauseEvaluation {
  label: string;
  matched: boolean;
  reason: string;
}

export interface EmailTemplatePreviewRequest {
  kind: EmailTemplateKind;
  clauses: EmailClause[];
  fields?: Record<string, string>;
  conditionContext?: string | null;
}

export interface EmailTemplatePreviewResponse {
  subject: string;
  html: string;
  matches: ClauseEvaluation[];
}
