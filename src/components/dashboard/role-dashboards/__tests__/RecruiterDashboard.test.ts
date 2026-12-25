import fs from 'fs';
import path from 'path';

/**
 * RECRUITER holds interview_questions:manage but not view_admin_console, so neither the
 * "Administration" sidebar entry nor the admin console's own tile grid is ever visible to this
 * role — the question bank built for #90 was reachable only by typing the URL directly (and until
 * this fix, redirected away again once there, since the page's own role check left RECRUITER out).
 * Same shape as HrAdministratorDashboard's own quick link.
 */
describe('Recruiter can reach the interview question bank', () => {
  it('links to it directly, since the usual admin-console path is invisible to this role', () => {
    const code = fs.readFileSync(
      path.join(process.cwd(), 'src', 'components', 'dashboard', 'role-dashboards', 'RecruiterDashboard.tsx'),
      'utf8',
    );

    expect(code).toContain('/settings/interview-questions');
  });
});
