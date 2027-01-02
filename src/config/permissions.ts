import { UserRole } from '@/contexts/AuthContext';

export const rolePermissions: Record<UserRole, string[]> = {
  PLATFORM_OWNER: [
    'view_dashboard',
    'platform_admin', 'manage_features', 'manage_tenants',
  ],
  ADMIN: [
    'view_admin_console',
    'view_approvals',
    'view_dashboard', 'manage_jobs', 'view_applications', 'view_applicants',
    'manage_pipeline', 'view_interviews', 'submit_interview_feedback', 'manage_interview_panel',
    'chase_interview_feedback',
    'request_interview_reschedule', 'action_interview_reschedule', 'manage_offers', 'view_internal_jobs',
    'manage_applications', 'manage_workflow', 'view_salary_data',
    'view_analytics', 'view_recruiter_analytics', 'view_reports',
    'manage_permissions', 'view_audit_logs', 'manage_departments', 'manage_reference_lists',
    'view_training', 'manage_training', 'manage_integrations', 'view_requisitions', 'manage_requisitions',
    'manage_job_profiles',
    // HR module permissions
    'manage_leave', 'view_attendance', 'manage_attendance', 'manage_documents',
    'view_performance', 'manage_performance', 'manage_engagement',
    'manage_compliance', 'view_own_profile',
    // Company documents
    'view_company_documents', 'manage_company_documents',
    // New permissions
    'custom_fields:manage', 'reference_check_questions:manage', 'interview_questions:manage',
    'interview_guides:manage', 'manage_onboarding', 'email_templates:manage',
    'contract_templates:manage',
    'feed:view', 'feed:post', 'feed:moderate',
  ],
  EXECUTIVE: [
    'view_approvals',
    'view_dashboard', 'view_internal_jobs',
    'view_analytics', 'view_reports', 'view_requisitions',
    // Read-only HR analytics access
    'view_performance', 'view_training',
  ],
  HR_MANAGER: [
    'view_admin_console',
    'view_approvals',
    'view_dashboard', 'manage_jobs', 'view_applications', 'view_applicants',
    'manage_pipeline', 'view_interviews', 'submit_interview_feedback', 'manage_interview_panel',
    'chase_interview_feedback',
    'request_interview_reschedule', 'action_interview_reschedule', 'manage_offers', 'view_internal_jobs',
    'manage_applications', 'manage_workflow', 'view_salary_data',
    'view_analytics', 'view_recruiter_analytics', 'view_reports',
    'view_training', 'manage_training', 'view_requisitions', 'manage_requisitions',
    'manage_job_profiles',
    // HR module permissions
    'manage_leave', 'view_attendance', 'manage_attendance', 'manage_documents',
    'view_performance', 'manage_performance', 'manage_engagement',
    'view_own_profile',
    // Company documents
    'view_company_documents', 'manage_company_documents',
    // Recruitment configuration this role owns: the question sets and guides panels work from.
    // Deliberately NOT manage_departments, manage_compliance or custom_fields:manage — those are
    // tenant configuration (org structure, POPIA/DSAR handling, record schema) rather than HR
    // work, and offering them here put three doors on the admin console that belong to an
    // administrator. The backend still admits HR_MANAGER to those APIs; this is the console
    // narrowing only, so nothing that already works elsewhere breaks.
    'reference_check_questions:manage', 'interview_questions:manage',
    'interview_guides:manage', 'manage_onboarding', 'email_templates:manage',
    'contract_templates:manage',
    'feed:view', 'feed:post', 'feed:moderate',
  ],
  LINE_MANAGER: [
    'view_dashboard', 'view_internal_jobs', 'view_own_profile',
    'view_training', 'view_performance',
    'manage_job_profiles',
    // Manager-specific
    'manage_leave', 'view_attendance', 'manage_attendance',
    // Self-service
    'manage_documents', 'view_company_documents',
    'manage_onboarding', 'feed:view', 'feed:post',
  ],
  HIRING_MANAGER: [
    'view_approvals',
    'view_dashboard', 'manage_jobs', 'view_applications',
    'manage_pipeline', 'view_interviews', 'submit_interview_feedback', 'chase_interview_feedback',
    'request_interview_reschedule', 'action_interview_reschedule',
    'manage_offers', 'view_internal_jobs',
    'view_analytics', 'view_requisitions', 'manage_requisitions',
    // Reports: a hiring manager runs and reads recruitment reports on their own
    // vacancies. Granted alongside ReportingController, which class-level
    // restricted /api/reports to ADMIN/HR_MANAGER/EXECUTIVE — without that
    // change this permission would only have produced a nav entry that 403s.
    // Report EXPORT is deliberately not granted: ReportExportController remains
    // ADMIN/HR_MANAGER, and the 'report-export' nav entry is pinned to match.
    'view_reports',
    // Applicants and Application Management were ADMIN/HR_MANAGER/RECRUITER
    // only — Hiring Managers could already reach every backend endpoint
    // these pages need to view the pipeline (search/statistics/attention/
    // filter-options on ApplicationManagementController, and /api/applicants
    // itself, all already allow HIRING_MANAGER) but had no nav entry or
    // page-level permission to get there.
    'view_applicants', 'manage_applications',
  ],
  RECRUITER: [
    'view_approvals',
    'view_dashboard', 'manage_jobs', 'view_applications', 'view_applicants',
    'manage_pipeline', 'view_interviews', 'submit_interview_feedback', 'manage_interview_panel',
    'chase_interview_feedback',
    'request_interview_reschedule', 'action_interview_reschedule',
    // InterviewQuestionBankController's write endpoints (createSet/addQuestion/removeQuestion/
    // importAiSuggestions) already admit RECRUITER — the frontend permission had drifted narrower
    // than the backend, redirecting a Recruiter away from the one screen meant for managing the
    // question sets they could already write to via the "AI Interview Questions" panel on
    // /interviews. No view_admin_console here (matches HR_ADMINISTRATOR's own narrower scope), so
    // reaching it needs the dashboard quick link, not the admin console.
    'interview_questions:manage',
    'interview_guides:manage', 'view_internal_jobs',
    'manage_applications', 'view_salary_data', 'manage_offers',
    'view_analytics', 'view_recruiter_analytics',
    // Raising requisitions is the recruiter's job. RequisitionController admits RECRUITER to
    // create/edit/submit and the reads; approve, reject and delete stay with ADMIN and
    // HR_MANAGER, so whoever raises a requisition still cannot approve it.
    'view_requisitions', 'manage_requisitions',
  ],
  // Supports talent acquisition with postings, interview scheduling, checks, offer packs and
  // onboarding. Not ADMIN. Sees candidates and approved requisitions but decides nothing about
  // either, so no manage_applications, manage_pipeline or manage_requisitions.
  HR_ADMINISTRATOR: [
    'view_approvals',
    'view_dashboard', 'manage_jobs', 'view_requisitions', 'view_internal_jobs',
    'view_applications', 'view_applicants',
    'view_interviews', 'chase_interview_feedback',
    'request_interview_reschedule', 'action_interview_reschedule', 'interview_questions:manage', 'interview_guides:manage',
    'manage_offers', 'manage_onboarding',
  ],
  INTERVIEWER: [
    'view_dashboard', 'view_interviews', 'submit_interview_feedback', 'request_interview_reschedule', 'view_internal_jobs',
  ],
  EMPLOYEE: [
    // Views and applies for internal jobs, and follows those applications through. No HR
    // self-service. Interviewing is the Interviewer role's job, not this one's.
    'view_dashboard', 'view_internal_jobs', 'view_own_profile',
    'manage_own_applications', 'view_own_interviews', 'view_own_offers',
  ],
  APPLICANT: [
    'browse_jobs', 'manage_own_applications', 'view_own_profile',
    'view_own_interviews', 'view_own_offers', 'view_internal_jobs',
  ],
};

/**
 * What each permission is, in words a person configuring roles can act on.
 *
 * <p>The catalogue lives beside the defaults deliberately. The product carried <b>two</b>
 * permission vocabularies — this one, which every navigation entry and gate actually reads, and a
 * second inside the Java `PermissionService` (`dash_view`, `admin_roles`, …) that was rendered on
 * the role-permissions page and enforced nothing anywhere. An administrator could tick and untick
 * that matrix all afternoon and change nothing at all.
 *
 * <p>There is now one vocabulary, and it is this one. The server stores only <em>deviations</em>
 * from the defaults above, so these forty-five ids are never restated in another language where
 * they could drift apart again.
 */
export interface PermissionDefinition {
  id: string;
  name: string;
  description: string;
  category: string;
  level: 'read' | 'write' | 'admin';
}

export const PERMISSION_CATEGORIES: { id: string; name: string }[] = [
  { id: 'recruitment', name: 'Recruitment' },
  { id: 'candidates', name: 'Candidates & applications' },
  { id: 'interviews', name: 'Interviews & offers' },
  { id: 'analytics', name: 'Analytics & reporting' },
  { id: 'people', name: 'People & HR' },
  { id: 'documents', name: 'Documents' },
  { id: 'self', name: 'Self-service' },
  { id: 'admin', name: 'Administration' },
];

export const PERMISSION_CATALOGUE: PermissionDefinition[] = [
  { id: 'view_dashboard', name: 'View dashboard', description: 'See the role dashboard and its summaries', category: 'analytics', level: 'read' },
  { id: 'view_analytics', name: 'View analytics', description: 'Open the analytics section', category: 'analytics', level: 'read' },
  { id: 'view_recruiter_analytics', name: 'View recruiter analytics', description: 'See per-recruiter performance', category: 'analytics', level: 'read' },
  { id: 'view_reports', name: 'View reports', description: 'Open and export reports', category: 'analytics', level: 'read' },
  { id: 'view_salary_data', name: 'View salary data', description: 'See pay ranges and offer amounts', category: 'analytics', level: 'read' },

  { id: 'manage_jobs', name: 'Manage vacancies', description: 'Create, edit and publish job postings', category: 'recruitment', level: 'write' },
  { id: 'view_requisitions', name: 'View requisitions', description: 'See requisitions and where each one is in approval', category: 'recruitment', level: 'read' },
  { id: 'manage_requisitions', name: 'Manage requisitions', description: 'Raise and progress requisitions', category: 'recruitment', level: 'write' },
  { id: 'manage_job_profiles', name: 'Manage job profile library', description: 'Create, edit, archive and reactivate entries in the job profile library', category: 'recruitment', level: 'write' },
  { id: 'view_approvals', name: 'View approvals', description: 'See items awaiting an approval decision', category: 'recruitment', level: 'read' },
  { id: 'manage_workflow', name: 'Manage workflow', description: 'Configure approval and pipeline workflow', category: 'recruitment', level: 'admin' },
  { id: 'view_internal_jobs', name: 'View internal jobs', description: 'See the internal job board', category: 'recruitment', level: 'read' },

  { id: 'view_applications', name: 'View applications', description: 'Open application records', category: 'candidates', level: 'read' },
  { id: 'manage_applications', name: 'Manage applications', description: 'Change application state and details', category: 'candidates', level: 'write' },
  { id: 'view_applicants', name: 'View candidates', description: 'Open candidate profiles', category: 'candidates', level: 'read' },
  { id: 'manage_pipeline', name: 'Manage pipeline', description: 'Move candidates between stages', category: 'candidates', level: 'write' },

  { id: 'view_interviews', name: 'View interviews', description: 'See the interview schedule', category: 'interviews', level: 'read' },
  { id: 'submit_interview_feedback', name: 'Submit interview feedback', description: 'Score and leave feedback on an interview', category: 'interviews', level: 'write' },
  { id: 'manage_interview_panel', name: 'Manage interview panel', description: 'Assign and remove interview panelists', category: 'interviews', level: 'write' },
  { id: 'manage_offers', name: 'Manage offers', description: 'Prepare, send and revise offers', category: 'interviews', level: 'write' },

  { id: 'view_performance', name: 'View performance', description: 'See performance reviews', category: 'people', level: 'read' },
  { id: 'manage_performance', name: 'Manage performance', description: 'Create and complete reviews', category: 'people', level: 'write' },
  { id: 'manage_engagement', name: 'Manage engagement', description: 'Run surveys and engagement programmes', category: 'people', level: 'write' },
  { id: 'view_training', name: 'View training', description: 'See training courses and enrolments', category: 'people', level: 'read' },
  { id: 'manage_training', name: 'Manage training', description: 'Create courses and manage enrolment', category: 'people', level: 'write' },
  { id: 'manage_leave', name: 'Manage leave', description: 'Request and approve leave', category: 'people', level: 'write' },
  { id: 'view_attendance', name: 'View attendance', description: 'See attendance records', category: 'people', level: 'read' },
  { id: 'manage_attendance', name: 'Manage attendance', description: 'Correct and approve attendance', category: 'people', level: 'write' },
  { id: 'manage_onboarding', name: 'Manage onboarding', description: 'Run onboarding for new starters', category: 'people', level: 'write' },

  { id: 'manage_documents', name: 'Manage documents', description: 'Upload and organise documents', category: 'documents', level: 'write' },
  { id: 'view_company_documents', name: 'View company documents', description: 'Read published company policies', category: 'documents', level: 'read' },
  { id: 'manage_company_documents', name: 'Manage company documents', description: 'Publish policies and require acknowledgement', category: 'documents', level: 'admin' },

  { id: 'browse_jobs', name: 'Browse jobs', description: 'Search and view open vacancies', category: 'self', level: 'read' },
  { id: 'manage_own_applications', name: 'Manage own applications', description: 'Apply for roles and track own applications', category: 'self', level: 'write' },
  { id: 'view_own_profile', name: 'View own profile', description: 'See and edit own profile', category: 'self', level: 'read' },
  { id: 'view_own_interviews', name: 'View own interviews', description: 'See own interview schedule', category: 'self', level: 'read' },
  { id: 'view_own_offers', name: 'View own offers', description: 'See offers made to oneself', category: 'self', level: 'read' },
  { id: 'feed:view', name: 'View the feed', description: 'Read the company feed', category: 'self', level: 'read' },
  { id: 'feed:post', name: 'Post to the feed', description: 'Publish to the company feed', category: 'self', level: 'write' },
  { id: 'feed:moderate', name: 'Moderate the feed', description: 'Remove or edit others’ posts', category: 'self', level: 'admin' },

  { id: 'view_admin_console', name: 'View the admin console', description: 'Open the administration home and see what needs attention', category: 'admin', level: 'read' },
  { id: 'manage_permissions', name: 'Manage permissions', description: 'Change what each role may do — this page', category: 'admin', level: 'admin' },
  { id: 'view_audit_logs', name: 'View audit logs', description: 'Read the tenant audit trail', category: 'admin', level: 'read' },
  { id: 'manage_departments', name: 'Manage departments', description: 'Add and retire departments', category: 'admin', level: 'admin' },
  { id: 'manage_reference_lists', name: 'Manage reference lists', description: 'Set the values job grade, work location and contract type may hold', category: 'admin', level: 'admin' },
  { id: 'manage_compliance', name: 'Manage compliance', description: 'Handle consents, DSARs and reminders', category: 'admin', level: 'admin' },
  { id: 'manage_integrations', name: 'Manage integrations', description: 'Connect and configure integrations', category: 'admin', level: 'admin' },
  { id: 'custom_fields:manage', name: 'Manage custom fields', description: 'Define custom fields on records', category: 'admin', level: 'admin' },
  { id: 'reference_check_questions:manage', name: 'Manage reference check questions', description: 'Edit the question set asked of every referee', category: 'admin', level: 'admin' },
  { id: 'interview_questions:manage', name: 'Manage interview questions', description: 'Create and edit interview question sets', category: 'admin', level: 'admin' },
  { id: 'request_interview_reschedule', name: 'Request a reschedule', description: 'Ask for an interview to be moved', category: 'interviews', level: 'write' },
  { id: 'action_interview_reschedule', name: 'Action reschedule requests', description: 'Accept or decline a request to move an interview', category: 'interviews', level: 'write' },
  { id: 'chase_interview_feedback', name: 'Chase interview write-ups', description: 'Ask a panel for an outstanding interview write-up', category: 'interviews', level: 'write' },
  { id: 'interview_guides:manage', name: 'Manage interview guides', description: 'Upload and retire the reusable interview guide library', category: 'admin', level: 'admin' },
  { id: 'email_templates:manage', name: 'Manage email templates', description: 'Edit the clause-based copy behind every candidate and staff email', category: 'admin', level: 'admin' },
  { id: 'contract_templates:manage', name: 'Manage contract templates', description: 'Edit the clause library behind offer letters and service contracts', category: 'admin', level: 'admin' },
  { id: 'platform_admin', name: 'Platform administration', description: 'Cross-tenant platform administration', category: 'admin', level: 'admin' },
  { id: 'manage_features', name: 'Manage features', description: 'Enable and disable product features', category: 'admin', level: 'admin' },
  { id: 'manage_tenants', name: 'Manage tenants', description: 'Create and configure tenants', category: 'admin', level: 'admin' },
];

/**
 * Permissions that cannot be revoked from the role that administers them.
 *
 * <p>Mirrors `PermissionService.LOCKED_PERMISSIONS` on the server, which is where it is enforced —
 * this copy only stops the interface offering a control the server will refuse. Removing
 * `manage_permissions` from ADMIN hides this page from the only people who could put it back, and
 * no amount of confirming makes that recoverable.
 */
export const LOCKED_PERMISSIONS: Partial<Record<UserRole, string[]>> = {
  ADMIN: ['manage_permissions'],
  PLATFORM_OWNER: ['platform_admin'],
};

/**
 * Permissions whose endpoint enforces a role list of its own.
 *
 * <p>{@code LOCKED_PERMISSIONS} stops a permission being <em>removed</em>. This is the other
 * direction, and it was missing: `effectivePermissions` added any granted override
 * unconditionally, so an administrator could switch `view_approvals` on for an interviewer, the
 * Approvals entry would appear in their menu, and `GET /api/approvals/pending` would answer 403 —
 * because it is guarded by `hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER',
 * 'EXECUTIVE')`. The menu said yes and the server said no, with nothing on screen admitting the
 * grant could not take effect.
 *
 * <p>The lists here are the endpoint's own `@PreAuthorize`, and a test reads that annotation out of
 * the controller and asserts they match — so this cannot drift into permitting something the server
 * refuses, or forbidding something it would allow.
 */
export const ROLE_GATED_PERMISSIONS: Record<string, UserRole[]> = {
  view_approvals: ['ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'EXECUTIVE', 'HR_ADMINISTRATOR'],
};

/**
 * Roles that may look but not change anything. The server refuses their writes
 * (ViewOnlyRoleMatcher), so no screen should offer them one.
 */
export function isViewOnlyRole(role: string | undefined | null): boolean {
  return role === 'EXECUTIVE';
}

/**
 * The role that prepares and coordinates but does not decide: it cannot move, rate or reject a
 * candidate, conduct or score an interview, publish or close a posting, raise a requisition, or
 * open the audit trail. The server refuses each of those, so screens use this to hide the control.
 */
export function isHrAdministrator(role: string | undefined | null): boolean {
  return role === 'HR_ADMINISTRATOR';
}

/**
 * Whether this role could hold this permission at all.
 *
 * <p>True for everything not role-gated: most endpoints check the permission, not the role, and
 * this must not quietly narrow them.
 */
export function canRoleHold(role: UserRole, permissionId: string): boolean {
  if (isViewOnlyRole(role)) {
    const permission = PERMISSION_CATALOGUE.find((p) => p.id === permissionId);
    if (permission && permission.level !== 'read') return false;
  }
  const admitted = ROLE_GATED_PERMISSIONS[permissionId];
  return admitted === undefined || admitted.includes(role);
}

export function isPermissionLocked(role: UserRole, permissionId: string): boolean {
  return (LOCKED_PERMISSIONS[role] ?? []).includes(permissionId);
}

/** One stored deviation from a role's defaults. */
export interface RolePermissionOverride {
  role: string;
  permissionId: string;
  granted: boolean;
}

/**
 * What a role may actually do: its defaults, plus grants, minus revocations.
 *
 * <p>Applying deviations to the defaults — rather than storing a snapshot of the whole set — means a
 * permission added to a role in a later release reaches every tenant, instead of being masked by a
 * copy taken the day an administrator first opened the page.
 */
export function effectivePermissions(
  role: UserRole,
  overrides: RolePermissionOverride[] = [],
): string[] {
  const effective = new Set(rolePermissions[role] ?? []);
  for (const o of overrides) {
    if (o.role !== role) continue;
    if (o.granted && canRoleHold(role, o.permissionId)) effective.add(o.permissionId);
    else if (!isPermissionLocked(role, o.permissionId)) effective.delete(o.permissionId);
  }
  return [...effective];
}
