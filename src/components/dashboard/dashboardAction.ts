import type { UserRole } from '@/contexts/AuthContext';

export interface DashboardAction {
  label: string;
  href: string;
  /** Hidden when an administrator has taken this permission away from the role. */
  permission?: string;
}

const NEW_REQUISITION: DashboardAction = {
  label: 'New requisition',
  href: '/requisitions/new',
  permission: 'manage_requisitions',
};

/**
 * The one thing each role starts from its dashboard. Null where the role starts nothing: Executives
 * only view, and an Interviewer's work arrives on its own.
 */
export const DASHBOARD_ACTION: Record<UserRole, DashboardAction | null> = {
  PLATFORM_OWNER: { label: 'Tenants', href: '/platform/tenants' },
  ADMIN: { label: 'Administration', href: '/admin', permission: 'view_admin_console' },
  EXECUTIVE: null,
  HR_MANAGER: NEW_REQUISITION,
  LINE_MANAGER: { label: 'Internal jobs', href: '/internal/jobs', permission: 'view_internal_jobs' },
  HIRING_MANAGER: NEW_REQUISITION,
  RECRUITER: NEW_REQUISITION,
  HR_ADMINISTRATOR: { label: 'Schedule interview', href: '/interviews/schedule', permission: 'view_interviews' },
  INTERVIEWER: null,
  EMPLOYEE: { label: 'Internal jobs', href: '/internal/jobs', permission: 'view_internal_jobs' },
  APPLICANT: { label: 'Browse jobs', href: '/candidate/jobs', permission: 'browse_jobs' },
};
