import { test, expect, Page, Route } from '@playwright/test';

/**
 * An HR Administrator's screens: what they can do is there, what they cannot is not, and no screen
 * calls an endpoint that would refuse them.
 */

/** Paths the server refuses this role. A page that asks for one is showing something it should not. */
const REFUSED =
  /^\/api\/(audit|employees|agencies|shortlisting|analytics|ai|sap-payroll|admin|talent-pools|salary-recommendations|vacancy-reports|document-templates|requisitions\/(summary|kpi-summary))/;

const APPLICATION = {
  id: 'app-1', applicantId: 'person-1', applicantName: 'Thandi Molefe', applicantEmail: 'thandi@example.com',
  jobTitle: 'Senior Developer', department: 'Technology', status: 'REFERENCE_CHECK',
  screeningNotes: 'Strong on systems design.', canScheduleInterview: true, canCreateOffer: true,
};
const INTERVIEW = {
  id: 'int-1', title: 'Technical interview', type: 'VIDEO', round: 'FIRST', status: 'SCHEDULED',
  scheduledAt: '2027-01-20T10:00:00', durationMinutes: 60, interviewerName: 'James Wilson',
  canBeStarted: true, canBeRescheduled: true, canBeCancelled: true,
};
const POSTING = {
  id: 'post-1', title: 'Senior Developer', department: 'Technology', status: 'PUBLISHED', applicationsCount: 3, viewsCount: 12,
  canBeEdited: true, canBeUnpublished: true, canBeClosed: true, createdAt: '2026-12-01T08:00:00',
  publishedAt: '2026-12-02T08:00:00',
};
const REQUISITION = {
  id: 'req-1', jobTitle: 'Senior Developer', department: 'Technology', location: 'Johannesburg',
  status: 'APPROVED', createdBy: 'someone', createdAt: '2026-12-01T08:00:00', updatedAt: '2026-12-02T08:00:00',
  approvalHistory: [],
};
const STARTERS = [
  { applicationId: 'app-2', name: 'Sipho Nkosi', jobTitle: 'Analyst', department: 'Finance', startDate: '2027-02-01', employeeId: null, employeeNumber: null, checklistId: null },
  { applicationId: 'app-3', name: 'Lerato Dube', jobTitle: 'Clerk', department: 'Finance', startDate: '2027-01-15', employeeId: 'emp-3', employeeNumber: 'EMP-003', checklistId: null },
];
const page1 = (content: unknown[]) => ({ content, totalElements: content.length, totalPages: 1, number: 0, size: 20 });

interface Traffic { refused: string[]; posts: Array<{ path: string; body: unknown }> }

async function open(page: Page, url: string): Promise<Traffic> {
  const traffic: Traffic = { refused: [], posts: [] };
  await page.addInitScript(() => {
    sessionStorage.setItem('jwt_token', 'e2e-token');
    sessionStorage.setItem('mock_user', JSON.stringify({
      id: 'hra-1', name: 'Naledi Admin', email: 'hra@example.com', role: 'HR_ADMINISTRATOR', tenantId: 'default',
      permissions: ['view_approvals', 'view_dashboard', 'manage_jobs', 'view_requisitions', 'view_internal_jobs',
        'view_applications', 'view_applicants', 'view_interviews', 'manage_offers', 'manage_onboarding'],
    }));
  });
  await page.route('**/api/**', async (route: Route) => {
    const request = route.request();
    const path = new URL(request.url()).pathname;
    const json = (body: unknown, status = 200) =>
      route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(body) });

    if (REFUSED.test(path)) {
      traffic.refused.push(path);
      return json({ error: 'Forbidden' }, 403);
    }
    if (request.method() === 'POST') {
      let body: unknown = null;
      try { body = request.postDataJSON(); } catch { /* not JSON */ }
      traffic.posts.push({ path, body });
      return json({ ...STARTERS[0], employeeId: 'emp-2', employeeNumber: 'EMP-002' }, 201);
    }
    switch (path) {
      case '/api/features/enabled':
        return json(['RECRUITMENT', 'EMPLOYEE_SELF_SERVICE', 'AI_ENABLED', 'AI_INTERVIEW_QUESTIONS', 'AI_JOB_DESCRIPTION', 'AI_SCREENING_SUMMARY']);
      case '/api/applications/app-1': return json(APPLICATION);
      case '/api/applications': return json(page1([APPLICATION]));
      case '/api/applicants': return json(page1([{ id: 'person-1', name: 'Thandi', surname: 'Molefe', fullName: 'Thandi Molefe', email: 'thandi@example.com' }]));
      case '/api/applicants/person-1': return json({ id: 'person-1', name: 'Thandi', surname: 'Molefe', fullName: 'Thandi Molefe', email: 'thandi@example.com' });
      case '/api/interviews/application/app-1': return json([INTERVIEW]);
      case '/api/interviews': return json(page1([INTERVIEW]));
      case '/api/interviews/summary':
        return json({ countsByStatus: {}, total: 1, awaitingWriteUp: 0, slotPassed: 0, nextSevenDays: 4, today: 0, awaitingWriteUpIds: [] });
      case '/api/background-checks/summary':
        return json({ 'app-1': { applicationId: 'app-1', requiredCheckTypes: ['CRIMINAL'], enforceCheckCompletion: true, checks: [], clearCount: 0, totalRequired: 1, hasAdverse: false, allClear: false, noneStarted: true } });
      case '/api/background-checks/check-types': return json([]);
      case '/api/job-postings/post-1': return json(POSTING);
      case '/api/job-postings/search': return json(page1([POSTING]));
      case '/api/requisitions': return json(page1([REQUISITION]));
      case '/api/requisitions/req-1': return json(REQUISITION);
      case '/api/requisitions/req-1/routing':
        return json({ chain: ['HR_MANAGER'], currentStage: null, rationale: 'HR approves every requisition.', escalated: false });
      case '/api/offers/search':
        return json(page1([
          { id: 'o-1', offerNumber: 'OFF-1', status: 'PENDING_APPROVAL', jobTitle: 'Analyst', baseSalary: 500000, currency: 'ZAR', createdAt: '2026-12-10T08:00:00' },
          { id: 'o-2', offerNumber: 'OFF-2', status: 'APPROVED', jobTitle: 'Clerk', baseSalary: 300000, currency: 'ZAR', createdAt: '2026-12-10T08:00:00' },
        ]));
      case '/api/offers/summary': return json({ countsByStatus: { APPROVED: 1 }, total: 2 });
      case '/api/onboarding/new-starters': return json(STARTERS);
      case '/api/onboarding/templates': return json([{ id: 't-1', name: 'Standard', isActive: true, items: [], department: null }]);
      case '/api/approvals/pending': return json({ items: [], unavailableSources: [], raisedByYou: [] });
    }
    if (/summary|unread-count|dashboard|branding|me$/.test(path)) return json({}, 404);
    return json([]);
  });
  await page.goto(url);
  return traffic;
}

const button = (page: Page, name: string | RegExp) => page.getByRole('button', { name, exact: typeof name === 'string' });

test('the dashboard and menu cover the five duties and nothing else', async ({ page }) => {
  const traffic = await open(page, '/dashboard');
  await expect(page.getByRole('heading', { name: 'HR Administrator' })).toBeVisible();
  await expect(page.getByRole('region', { name: 'Interviews' })).toContainText('4 in the next 7 days');
  await expect(page.getByRole('region', { name: 'New starters' })).toContainText('2 without');
  for (const href of ['/pipeline', '/employee', '/admin', '/ai-tools', '/analytics']) {
    await expect(page.locator(`a[href="${href}"]`)).toHaveCount(0);
  }
  expect(traffic.refused).toEqual([]);
});

test('a candidate record allows scheduling and checks, not decisions', async ({ page }) => {
  const traffic = await open(page, '/applications/app-1');
  await expect(page.getByRole('region', { name: 'Background checks' })).toContainText(/criminal/i);
  await expect(page.getByText('Strong on systems design.').first()).toBeVisible();
  for (const name of ['Save Note', 'Start', 'Give Feedback', 'Show full audit log', /reject/i, /AI Candidate Assist/]) {
    await expect(button(page, name)).toHaveCount(0);
  }
  expect(traffic.refused).toEqual([]);
});

test('an unapproved offer has no approve button and an approved one can be sent', async ({ page }) => {
  const traffic = await open(page, '/offers');
  await page.getByRole('button', { name: /^All/ }).click();
  await expect(button(page, 'Send')).toHaveCount(1);
  await expect(button(page, 'Approve')).toHaveCount(0);
  expect(traffic.refused).toEqual([]);
});

test('requisitions are read-only and lead to a posting', async ({ page }) => {
  const traffic = await open(page, '/requisitions');
  await expect(page.getByText('Senior Developer').first()).toBeVisible();
  await expect(button(page, 'New requisition')).toHaveCount(0);
  await page.goto('/requisitions/req-1');
  await expect(button(page, 'Create Job Posting')).toBeVisible();
  await expect(button(page, 'Mark Filled')).toHaveCount(0);
  await expect(button(page, 'Show full audit log')).toHaveCount(0);
  expect(traffic.refused).toEqual([]);
});

test('a posting can be edited and advertised, not closed or deleted', async ({ page }) => {
  const traffic = await open(page, '/job-postings');
  await page.getByRole('button', { name: /^All/ }).click();
  await expect(page.getByTitle('Edit')).toBeVisible();
  await expect(page.getByTitle('Delete')).toHaveCount(0);
  await button(page, 'View Details').click();
  await expect(button(page, 'Publish to All Channels')).toBeVisible();
  for (const name of ['Close Posting', 'Unpublish']) await expect(button(page, name)).toHaveCount(0);

  await page.goto('/job-postings/post-1');
  await expect(page.getByRole('heading', { name: 'Senior Developer' }).first()).toBeVisible();
  for (const name of [/^Close/, /^Unpublish/, /^Publish/]) await expect(button(page, name)).toHaveCount(0);
  await expect(page.getByRole('region', { name: 'Agency sourcing' })).toHaveCount(0);
  expect(traffic.refused).toEqual([]);
});

test('an applicant record cannot be edited', async ({ page }) => {
  const traffic = await open(page, '/applicants');
  await expect(page.getByText('Thandi Molefe').first()).toBeVisible();
  await expect(button(page, /Add Applicant/)).toHaveCount(0);
  expect(traffic.refused).toEqual([]);
});

test('a new starter gets an employee record, then a checklist', async ({ page }) => {
  const traffic = await open(page, '/onboarding');
  const starters = page.getByRole('region', { name: 'New starters' });
  await starters.getByRole('button', { name: 'Create employee record' }).click();
  await expect(starters.getByLabel('Start date')).toHaveValue('2027-02-01');
  await starters.getByRole('button', { name: 'Create record' }).click();
  await expect.poll(() => traffic.posts).toContainEqual({
    path: '/api/onboarding/new-starters/app-2/employee',
    body: { hireDate: '2027-02-01', jobTitle: 'Analyst', department: 'Finance' },
  });

  await starters.getByRole('button', { name: 'Start onboarding' }).click();
  await expect(page.locator('#onboarding-employee')).toHaveValue('emp-3');
  expect(traffic.refused).toEqual([]);
});
