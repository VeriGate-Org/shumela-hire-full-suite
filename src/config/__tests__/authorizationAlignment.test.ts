import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { getHiddenSectionsForRole, navigationRegistry } from '@/config/navigationRegistry';
import { ADMIN_AREAS } from '@/components/admin/console';
import { rolePermissions } from '@/config/permissions';
import type { UserRole } from '@/contexts/AuthContext';

const ALL_ROLES = Object.keys(rolePermissions) as UserRole[];

function rolesWithPermissions(requiredPermissions: string[]): UserRole[] {
  return ALL_ROLES.filter((role) =>
    requiredPermissions.every((permission) => rolePermissions[role].includes(permission)),
  );
}

/**
 * Roles who can reach a route, whether it is offered by the sidebar or by the admin console.
 *
 * <p>Nine administration entries were removed from the sidebar in favour of the console, which
 * tiles the same pages. The alignment between who is offered a route and what the backend permits
 * has to follow the areas rather than disappear with the entries — so an id is looked up in both
 * places.
 */
function expectNavRoles(navId: string, expected: UserRole[]) {
  const entry = navigationRegistry.find((item) => item.id === navId);
  const tile = ADMIN_AREAS.find((a) => a.id === navId);
  expect(entry ?? tile).toBeDefined();

  if (!entry) {
    expect(rolesWithPermissions([tile!.permission]).sort()).toEqual([...expected].sort());
    return;
  }

  let actual = rolesWithPermissions(entry.requiredPermissions);
  // allowedRoles is a UI-only allow-list on top of the permission check —
  // e.g. talent-pools/agencies share view_applicants with 'applicants' but
  // are deliberately pinned to a narrower role set so that granting a role
  // view_applicants for Applicants' sake doesn't silently also unlock
  // these two. Without this, the test would only ever see the permission
  // side and miss that narrowing entirely.
  if (entry.allowedRoles) {
    const allowed = new Set(entry.allowedRoles);
    actual = actual.filter((role) => allowed.has(role));
  }
  actual = actual.sort();
  const sortedExpected = [...expected].sort();
  expect(actual).toEqual(sortedExpected);
}

describe('Authorization alignment', () => {
  it('keeps high-risk navigation routes aligned with backend role policies', () => {
    expectNavRoles('agencies', ['ADMIN', 'HR_MANAGER', 'RECRUITER']);
    expectNavRoles('talent-pools', ['ADMIN', 'HR_MANAGER', 'RECRUITER']);
    expectNavRoles('offers', ['ADMIN', 'HIRING_MANAGER', 'HR_MANAGER', 'RECRUITER', 'HR_ADMINISTRATOR']);
    expectNavRoles('workflow', ['ADMIN', 'HR_MANAGER']);
    // 'application-management' was retired: its bulk actions and export moved onto the
    // applications queue, so the queue is what now needs to stay aligned. It carries the wider
    // audience of the two, which is the point — a recruiter should not have to leave the list to
    // act on it.
    expectNavRoles('applications', ['ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR']);
    expectNavRoles('applicants', ['ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR']);
    // IntegrationStatusController, SageIntegrationController and SsoController are all ADMIN-only
    // at the method level — HR_MANAGER previously saw this settings area too, backed only by a
    // frontend permission that outran the real backend (and for sso-configuration specifically,
    // the backend was already ADMIN-only; the expectation below had simply drifted).
    expectNavRoles('integrations', ['ADMIN']);
    // ReportingController admits HIRING_MANAGER as of the same change that
    // granted the role view_reports — a hiring manager reads reports on their
    // own vacancies.
    expectNavRoles('reports', ['ADMIN', 'EXECUTIVE', 'HR_MANAGER', 'HIRING_MANAGER']);
    expectNavRoles('audit-logs', ['ADMIN']);
    expectNavRoles('permissions', ['ADMIN']);
    expectNavRoles('recruiter-dashboard', ['ADMIN', 'HR_MANAGER', 'RECRUITER']);
    expectNavRoles('analytics', ['ADMIN', 'EXECUTIVE', 'HIRING_MANAGER', 'HR_MANAGER', 'RECRUITER']);
    // Narrower than the GET in ReferenceCheckController (which also admits RECRUITER and
    // HR_ADMINISTRATOR) — editing what every future reference check asks is a tenant-wide
    // configuration change, not a read a recruiter needs for a phone call.
    expectNavRoles('reference-check-questions', ['ADMIN', 'HR_MANAGER']);
    // RECRUITER and HR_ADMINISTRATOR both hold interview_questions:manage, matching
    // InterviewQuestionBankController's write endpoints (createSet/addQuestion/removeQuestion/
    // importAiSuggestions all admit RECRUITER too) — a Recruiter can already write to these sets
    // via the API, so the frontend permission previously leaving them off this page's own role
    // check just redirected them away from managing directly what they could already change
    // another way.
    expectNavRoles('interview-questions', ['ADMIN', 'HR_MANAGER', 'RECRUITER', 'HR_ADMINISTRATOR']);
    // Wider than the question bank by one: RECRUITER too, matching DocumentLibraryController's
    // own write roles (upload admits ADMIN/HR_MANAGER/RECRUITER/HR_ADMINISTRATOR). Granting the
    // nav entry to anyone the backend would refuse just produces a screen that 403s.
    expectNavRoles('interview-guides', ['ADMIN', 'HR_MANAGER', 'RECRUITER', 'HR_ADMINISTRATOR']);
  });

  it('offers an Employee internal jobs, their own applications and nothing else', () => {
    const hidden = getHiddenSectionsForRole('EMPLOYEE');
    const offered = navigationRegistry
      .filter((entry) => !hidden.includes(entry.section))
      .filter((entry) => entry.requiredPermissions.every((p) => rolePermissions.EMPLOYEE.includes(p)))
      .filter((entry) => !entry.allowedRoles || entry.allowedRoles.includes('EMPLOYEE'))
      .map((entry) => entry.id);

    expect(offered.sort()).toEqual([
      'dashboard', 'employee-internal-jobs', 'my-applications', 'interview-schedule', 'my-offers', 'my-profile', 'help',
    ].sort());
  });

  it('offers an HR Administrator exactly the screens for coordinating recruitment and onboarding', () => {
    const offered = navigationRegistry
      .filter((entry) => entry.requiredPermissions.every((p) => rolePermissions.HR_ADMINISTRATOR.includes(p)))
      .filter((entry) => !entry.allowedRoles || entry.allowedRoles.includes('HR_ADMINISTRATOR'))
      .map((entry) => entry.id);

    // No pipeline, talent pools, employee directory, analytics, AI tools or administration.
    expect(offered.sort()).toEqual([
      'dashboard', 'job-postings', 'job-templates', 'requisitions', 'internal-jobs', 'applications',
      'applicants', 'interviews', 'offers', 'approvals', 'new-starter-onboarding', 'help',
    ].sort());
  });

  it('restricts platform owner to platform administration permissions', () => {
    expect(rolePermissions.PLATFORM_OWNER).toEqual([
      'view_dashboard',
      'platform_admin',
      'manage_features',
      'manage_tenants',
    ]);
  });

  it('aligns new HR module nav entries with correct roles', () => {
    expectNavRoles('leave', ['ADMIN', 'HR_MANAGER', 'LINE_MANAGER']);
    expectNavRoles('time-attendance', ['ADMIN', 'HR_MANAGER', 'LINE_MANAGER']);
    expectNavRoles('shift-scheduling', ['ADMIN', 'HR_MANAGER', 'LINE_MANAGER']);
    expectNavRoles('employee-self-service', ['ADMIN', 'HR_MANAGER', 'LINE_MANAGER', 'EMPLOYEE', 'APPLICANT']);
    expectNavRoles('training', ['ADMIN', 'HR_MANAGER', 'LINE_MANAGER', 'EXECUTIVE']);
    expectNavRoles('performance', ['ADMIN', 'HR_MANAGER', 'LINE_MANAGER', 'EXECUTIVE']);
    expectNavRoles('engagement', ['ADMIN', 'HR_MANAGER']);
    // Tenant configuration, not HR work: POPIA/DSAR handling, org structure and the record schema
    // are an administrator's job, and offering them put three doors on the HR Manager's admin
    // console that role has no business opening. Pinned here so a future permission tidy-up cannot
    // hand them back by accident. The backend still admits HR_MANAGER to these APIs — this is the
    // console narrowing only.
    expectNavRoles('compliance', ['ADMIN']);
    expectNavRoles('departments', ['ADMIN']);
    expectNavRoles('custom-fields', ['ADMIN']);
    // Narrower than ReferenceValueController, whose writes admit HR_MANAGER too — the same console
    // narrowing departments carries, for the same reason: which values a field may hold is tenant
    // configuration, not HR work. The capability is unchanged; only the door is.
    expectNavRoles('reference-lists', ['ADMIN']);
    expectNavRoles('hr-analytics', ['ADMIN', 'HR_MANAGER', 'EXECUTIVE', 'HIRING_MANAGER', 'RECRUITER']);
    // ReportExportController is ADMIN/HR_MANAGER only — EXECUTIVE was never
    // admitted, so the entry it used to get here would have 403'd. The nav
    // entry now pins the role set instead of inheriting it from view_reports.
    expectNavRoles('report-export', ['ADMIN', 'HR_MANAGER']);
    expectNavRoles('sage-integration', ['ADMIN']);
    expectNavRoles('sso-configuration', ['ADMIN']);
  });

  /**
   * Component-level role gates drift from the backend silently.
   *
   * ShortlistingPanel hides its whole action bar behind a MANAGE_ROLES literal. When
   * HIRING_MANAGER was missing from it, hiring managers saw the score table with no
   * Recalculate, no Auto-Shortlist and no Override — while the backend authorised every one
   * of those calls. Nothing failed; the affordance simply was not rendered, which presents as
   * a dead button rather than as a permission boundary.
   *
   * Read as text rather than imported, because the constant is module-private and the point
   * is to pin the literal a future edit would change.
   */
  it('keeps ShortlistingPanel MANAGE_ROLES aligned with ShortlistingController', () => {
    const source = readFileSync(
      join(process.cwd(), 'src/components/ShortlistingPanel.tsx'),
      'utf8',
    );

    const match = source.match(/const MANAGE_ROLES = \[([^\]]+)\]/);
    expect(match).not.toBeNull();

    const actual = match![1]
      .split(',')
      .map((r) => r.trim().replace(/['"]/g, ''))
      .filter(Boolean)
      .sort();

    // ShortlistingController @PreAuthorize on calculate, auto-shortlist, scores and override.
    expect(actual).toEqual(['ADMIN', 'HIRING_MANAGER', 'HR_MANAGER', 'RECRUITER'].sort());
  });
});

describe('reschedule requests are asked for by one role set and decided by another', () => {
  // Register #118. An interviewer cannot reschedule, cancel or postpone — each emails the
  // candidate in IDC's name — so they ask instead. If the deciding permission ever reached
  // INTERVIEWER the restriction would be decorative: accepting a request reschedules.
  it('interviewers may ask, and may not decide', () => {
    expect(rolesWithPermissions(['request_interview_reschedule'])).toContain('INTERVIEWER');
    expect(rolesWithPermissions(['action_interview_reschedule'])).not.toContain('INTERVIEWER');
  });

  it('every role that can decide can also ask, so the queue is reachable from either side', () => {
    const deciders = rolesWithPermissions(['action_interview_reschedule']);
    const askers = rolesWithPermissions(['request_interview_reschedule']);
    expect(deciders.length).toBeGreaterThan(0);
    deciders.forEach((role) => expect(askers).toContain(role));
  });

  it('candidates and employees are nowhere near either', () => {
    for (const permission of ['request_interview_reschedule', 'action_interview_reschedule']) {
      const roles = rolesWithPermissions([permission]);
      expect(roles).not.toContain('APPLICANT');
      expect(roles).not.toContain('EMPLOYEE');
    }
  });
});
