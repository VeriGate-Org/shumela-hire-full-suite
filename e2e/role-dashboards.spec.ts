import { test, expect, Page, Route } from '@playwright/test';
import { rolePermissions } from '../src/config/permissions';

/**
 * Every role's dashboard, in a recruitment-only organisation and in one with the HR modules.
 *
 * The server below refuses what the real one refuses, so a dashboard that asks for something its
 * role may not read fails here.
 */

type Role = keyof typeof rolePermissions;

const RECRUITMENT_ONLY = ['RECRUITMENT', 'POPIA_COMPLIANCE', 'AI_ENABLED', 'ADVANCED_ANALYTICS', 'REPORT_EXPORT', 'CUSTOM_BRANDING'];
const FULL = [...RECRUITMENT_ONLY, 'LEAVE_MANAGEMENT', 'TIME_ATTENDANCE', 'SHIFT_SCHEDULING', 'EMPLOYEE_SELF_SERVICE',
  'TRAINING_MANAGEMENT', 'RECOGNITION_REWARDS', 'SOCIAL_FEED'];

const inDays = (days: number, hour = 10) => {
  const d = new Date();
  d.setDate(d.getDate() + days);
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}T${String(hour).padStart(2, '0')}:00:00`;
};
const page1 = (content: unknown[]) => ({ content, totalElements: content.length, totalPages: 1, number: 0 });

const STAFF: Role[] = ['ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER'];
const CANDIDATE: Role[] = ['APPLICANT', 'EMPLOYEE'];
const REQUISITION = { id: 'req-1', jobTitle: 'Head of Risk', department: 'Risk', location: 'Sandton', status: 'APPROVED', createdAt: inDays(-20), teamMemberIds: ['u-1'] };
const APPLICANT = { id: 'person-1', name: 'Thandi', surname: 'Molefe' };
const APPLICATIONS = [
  ['a1', 'Risk Analyst', 'OFFERED'], ['a2', 'Credit Manager', 'INTERVIEW_SCHEDULED'], ['a3', 'Data Engineer', 'REFERENCE_CHECK'],
  ['a4', 'Office Manager', 'REJECTED'], ['a5', 'Fund Accountant', 'SUBMITTED'], ['a6', 'Legal Adviser', 'SUBMITTED'],
].map(([id, jobTitle, status], i) => ({ id, jobTitle, status, department: 'Finance', submittedAt: inDays(-i - 2), applicant: APPLICANT }));
const APPROVAL = { id: 'req-9', kind: 'REQUISITION', title: 'Treasury Analyst', raisedBy: 'Sipho Dlamini', waitingSince: inDays(-6), assignment: 'YOURS' };
const RAISED = { id: 'req-8', kind: 'REQUISITION', title: 'Actuary', waitingSince: inDays(-3), waitingOn: 'HR approval · Lebo Ntuli' };

/** Path, the roles the server lets in, and the body. First match wins. */
const API: Array<[RegExp, Role[] | 'ALL', (role: Role) => unknown]> = [
  [/^\/api\/approvals\/pending$/, [...STAFF, 'EXECUTIVE', 'HR_ADMINISTRATOR'], (role) => {
    const approver = role === 'ADMIN' || role === 'HR_MANAGER';
    return { items: approver ? [APPROVAL] : [], raisedByYou: approver ? [] : [RAISED], approver, unavailableSources: {},
      partial: false, total: approver ? 1 : 0, assignedToYou: approver ? 1 : 0, countsByKind: {}, valueHeldUp: null };
  }],
  [/^\/api\/requisitions\/summary$/, [...STAFF, 'EXECUTIVE'], () => ({ countsByStatus: { APPROVED: 4, PENDING_HR_APPROVAL: 2 }, total: 9, awaitingDecision: 2, oldestWaitingDays: 8, medianDaysToApproval: 5 })],
  [/^\/api\/requisitions\/kpi-summary$/, [...STAFF, 'EXECUTIVE'], () => ({ countsByBucket: { ON_TRACK: 3, ACTIVE_AND_MISSED: 1, CLOSED_AFTER_MISSING: 0, NO_KPI_APPLIED: 0 }, itemsByBucket: { ON_TRACK: [], ACTIVE_AND_MISSED: [], CLOSED_AFTER_MISSING: [], NO_KPI_APPLIED: [] }, totalConsidered: 4, unbucketed: 0 })],
  [/^\/api\/requisitions$/, [...STAFF, 'EXECUTIVE', 'HR_ADMINISTRATOR'], () => page1([REQUISITION, { ...REQUISITION, id: 'req-2', jobTitle: 'Company Secretary', teamMemberIds: [] }])],
  [/^\/api\/job-postings\/summary$/, [...STAFF, 'HR_ADMINISTRATOR'], () => ({ total: 9, openToApplicants: 5, pastDeadline: 1, awaitingApproval: 0, applicationsReceived: 40 })],
  [/^\/api\/interviews\/assigned$/, [...STAFF, 'INTERVIEWER'], () => [
    { id: 'i1', candidateName: 'Thandi Molefe', jobTitle: 'Risk Analyst', type: 'PANEL', round: 'FINAL', status: 'SCHEDULED', scheduledAt: inDays(1), durationMinutes: 60, meetingRoom: 'Boardroom 2', lead: false, feedbackOwed: false },
    { id: 'i2', candidateName: 'Kagiso Mokoena', jobTitle: 'Credit Manager', type: 'PHONE', round: 'SCREENING', status: 'COMPLETED', scheduledAt: inDays(-2), durationMinutes: 60, lead: true, feedbackOwed: true },
  ]],
  [/^\/api\/interviews\/application\//, [...STAFF, 'HR_ADMINISTRATOR', 'INTERVIEWER', ...CANDIDATE], () => []],
  [/^\/api\/interviews\/mine$/, ['HIRING_MANAGER', 'ADMIN'], () => [{ id: 'i1', type: 'PANEL', status: 'SCHEDULED', scheduledAt: inDays(1), application: APPLICATIONS[1] }]],
  [/^\/api\/interviews\/summary$/, [...STAFF, 'INTERVIEWER', 'HR_ADMINISTRATOR'], () => ({ countsByStatus: {}, total: 6, awaitingWriteUp: 2, slotPassed: 0, nextSevenDays: 4, today: 1 })],
  [/^\/api\/offers\/summary$/, [...STAFF, 'HR_ADMINISTRATOR'], () => ({ countsByStatus: { APPROVED: 1, SENT: 3 }, withCandidate: 3, expiringSoon: 1, lapsed: 0, total: 6 })],
  [/^\/api\/offers\/applicant\//, [...STAFF, ...CANDIDATE], () => [{ id: 'o1', status: 'SENT', jobTitle: 'Risk Analyst', offerExpiryDate: inDays(5) }, { id: 'o2', status: 'DRAFT' }]],
  [/^\/api\/reference-checks\/needs-follow-up$/, ['ADMIN', 'HR_MANAGER', 'RECRUITER', 'HR_ADMINISTRATOR'], () => [{ id: 'r1' }]],
  [/^\/api\/onboarding\/new-starters$/, ['ADMIN', 'HR_MANAGER', 'HR_ADMINISTRATOR'], () => [{ applicationId: 'a', checklistId: null }]],
  [/^\/api\/analytics\/recruiter-overview$/, STAFF, () => ({ openAdverts: 5, advertsPastDeadline: 1, applications: 40, applicationsLast7Days: 6, unscreened: 7, inProcess: 5, atOffer: 1, hired: 12, hiredThisYear: 4, advertsClosingSoon: 2, interviewsAwaitingFeedback: 2, offersExpiringSoon: 1, offersLapsed: 0, offersSettled: 1, offersAccepted: 1, pipelineAvailable: false })],
  [/^\/api\/analytics\/recruiter-jobs$/, STAFF, () => ({ jobs: [{ requisitionId: 'req-1', postingId: 'p1', jobTitle: 'Compliance Officer', department: 'Risk', grade: 'P-Band', advert: 'OPEN', closesAt: inDays(3), daysOpen: 70, workingDaysElapsed: 50, targetWorkingDays: 45, timeToHire: 'OVERDUE', candidates: { toScreen: 7, screening: 3, interview: 2, offer: 1, hired: 0, ended: 337 } }], timeToHire: { ON_TARGET: 3, TARGET_MET: 1, OVERDUE: 1, CLOSED_LATE: 0, NO_TARGET: 0 } })],
  [/^\/api\/analytics\/hr-overview$/, ['ADMIN', 'HR_MANAGER', 'EXECUTIVE'], () => ({ headcount: { totalEmployees: 412, newHiresThisMonth: 5, terminationsThisMonth: 2 }, turnover: { annualTurnoverRate: 8.5 }, departmentDistribution: [{ department: 'Risk', count: 40, percentage: 10 }] })],
  [/^\/api\/applications\/manage\/search$/, STAFF, () => page1(APPLICATIONS)],
  [/^\/api\/applications\/manage\/mine$/, ['HIRING_MANAGER', 'ADMIN'], () => APPLICATIONS],
  [/^\/api\/job-postings\/mine$/, ['HIRING_MANAGER', 'ADMIN'], () => [{ id: 'p1', title: 'Risk Analyst', status: 'PUBLISHED', applicationsCount: 6 }]],
  [/^\/api\/shortlisting\/mine$/, ['HIRING_MANAGER', 'ADMIN'], () => []],
  [/^\/api\/applicants\/me$/, 'ALL', () => APPLICANT],
  [/^\/api\/applications\/applicant\//, [...STAFF, 'HR_ADMINISTRATOR', ...CANDIDATE], () => APPLICATIONS],
  [/^\/api\/ads\/internal\/board$/, 'ALL', () => ({ data: { open: 1, roles: [{ id: 1, title: 'Treasury Clerk', department: 'Finance', status: 'PUBLISHED', closingDate: inDays(9) }, { id: 2, title: 'Closed Role', status: 'EXPIRED' }] } })],
  [/^\/api\/job-profiles$/, [...STAFF, 'LINE_MANAGER', 'EXECUTIVE'], () => [{ id: 'jp1' }, { id: 'jp2' }]],
  [/^\/api\/admin\/users$/, ['ADMIN'], () => ({ content: [], totalElements: 57 })],
  [/^\/api\/audit\/all$/, ['ADMIN', 'HR_MANAGER'], () => page1([{ id: 'l1', action: 'APPROVE', entityType: 'REQUISITION', userName: 'Lebo Ntuli', timestamp: inDays(0, 1) }])],
  [/^\/api\/compliance\/popia\/dsar$/, ['ADMIN', 'HR_MANAGER'], () => page1([{ id: 'd1', status: 'PENDING', dueDate: inDays(-3) }])],
  [/^\/api\/employees\/emp-1\/direct-reports$/, ['ADMIN', 'HR_MANAGER', 'LINE_MANAGER'], () => [{ id: 'emp-2', firstName: 'Anele', lastName: 'Zulu', jobTitle: 'Clerk' }]],
  [/^\/api\/leave\/requests\/pending$/, ['ADMIN', 'HR_MANAGER', 'LINE_MANAGER'], () => [{ id: 'l1', employeeName: 'Anele Zulu', leaveTypeName: 'Annual', startDate: inDays(9), endDate: inDays(12) }]],
  [/^\/api\/attendance\/overtime\/pending$/, ['ADMIN', 'HR_MANAGER', 'LINE_MANAGER'], () => [
    { id: 'ot1', employee: { id: 'emp-2', firstName: 'Anele', lastName: 'Zulu' }, date: inDays(-1), hours: 3 },
    { id: 'ot2', employee: { id: 'emp-99', firstName: 'Someone', lastName: 'Else' }, date: inDays(-1), hours: 2 }]],
  [/^\/api\/platform\/tenants$/, ['PLATFORM_OWNER'], () => page1([{ id: 't1', name: 'Acme', subdomain: 'acme', status: 'ACTIVE', plan: 'STANDARD' }, { id: 't2', name: 'Umbrella', subdomain: 'umbrella', status: 'SUSPENDED', plan: 'STARTER' }])],
  [/^\/api\/platform\/features$/, ['PLATFORM_OWNER'], () => [{ id: 1, active: true }, { id: 2, active: false }]],
];

/** Calls the page frame makes for everyone; not the dashboard's own. */
const FRAME = /lookups$|notification|branding|tenants?\/|features\/enabled|role-permission|permission-overrides|auth\/me|public\//;

async function open(page: Page, role: Role, features: string[]) {
  test.slow();
  page.setDefaultNavigationTimeout(90_000);
  await page.setViewportSize({ width: 1440, height: 1500 });
  const problems: string[] = [];
  page.on('pageerror', (error) => problems.push(`page error: ${error.message}`));
  await page.addInitScript(([r, permissions]) => {
    sessionStorage.setItem('jwt_token', 'e2e-token');
    sessionStorage.setItem('mock_user', JSON.stringify({
      id: 'u-1', employeeId: 'emp-1', name: 'Naledi Khumalo', email: 'e2e@example.com', role: r, permissions, tenantId: 'default',
    }));
  }, [role, rolePermissions[role]] as const);
  await page.route('**/api/**', async (route: Route) => {
    const path = new URL(route.request().url()).pathname;
    const reply = (body: unknown, status = 200) =>
      route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(body) });
    if (path === '/api/features/enabled') return reply(features);
    const match = API.find(([pattern]) => pattern.test(path));
    if (match) {
      if (match[1] === 'ALL' || match[1].includes(role)) return reply(match[2](role));
      problems.push(`refused: ${path}`);
      return reply({ error: 'Forbidden' }, 403);
    }
    if (!FRAME.test(path)) problems.push(`not expected: ${path}`);
    return reply({}, 404);
  });
  await page.goto('/dashboard');
  // Drawn first, then loaded: before anything is drawn there is no "Loading…" to wait for either.
  await expect(page.locator('main h1').first()).toBeVisible({ timeout: 30_000 });
  await expect(page.getByText('Loading…')).toHaveCount(0, { timeout: 30_000 });
  return problems;
}

const main = (page: Page) => page.locator('main').first();
const region = (page: Page, name: string) => page.getByRole('region', { name, exact: true });
const HR_ONLY = /^\/(leave|time-attendance|shift-scheduling|employee|onboarding|performance|training|engagement|feed|executive\/(budget|leadership|overview|planning))/;

/** What must be on each dashboard, and the band's one action. */
const EXPECTED: Record<Role, { says: string[]; action: string | null; never?: string[] }> = {
  ADMIN: { says: ['1 personal data request is past its 30-day deadline.', '57 with an account', 'Treasury Analyst', 'Approve requisition'], action: 'Administration', never: ['Uptime', 'CPU', 'Backup'] },
  HR_MANAGER: { says: ['1 approval is waiting.', 'Treasury Analyst', '5 open to applicants', '4 in the next 7 days', '3 with candidates'], action: 'New requisition' },
  EXECUTIVE: { says: ['2 requisitions are waiting for HR approval.', '9 in total', '4 open to be filled', 'Head of Risk'], action: null, never: ['waiting on you'] },
  LINE_MANAGER: { says: ['Treasury Clerk', '2 in the library'], action: 'Internal jobs' },
  HIRING_MANAGER: { says: ['candidates are waiting on a decision from you', '5 candidates in play', 'Thandi Molefe', 'Actuary', 'Tomorrow'], action: 'New requisition', never: ['Hiring performance indicators', 'Unnamed'] },
  RECRUITER: { says: ['1 advert is past its closing date.', '7 applications have not been screened', 'Actuary', 'with HR approval · Lebo Ntuli', 'Thandi Molefe'], action: 'New requisition' },
  HR_ADMINISTRATOR: { says: ['1 approved offer is ready to send.', 'Head of Risk', '2 approved requisitions'], action: 'Schedule interview', never: ['Company Secretary'] },
  INTERVIEWER: { says: ['1 interview needs your feedback.', 'Thandi Molefe', 'Boardroom 2', 'Kagiso Mokoena'], action: null },
  EMPLOYEE: { says: ['1 offer is waiting for your answer.', 'All 6 of your applications', 'Treasury Clerk'], action: 'Internal jobs', never: ['notify your manager', 'Closed Role'] },
  APPLICANT: { says: ['1 offer is waiting for your answer.', 'All 6 of your applications', 'Risk Analyst'], action: 'Browse jobs', never: ['Profile Strength', 'Treasury Clerk'] },
  PLATFORM_OWNER: { says: ['1 tenant is not active.', 'Umbrella', '2 in total', '1 switched off'], action: 'Tenants' },
};

for (const role of Object.keys(EXPECTED) as Role[]) {
  test(`${role}: relevant in a recruitment-only organisation`, async ({ page }, info) => {
    const problems = await open(page, role, RECRUITMENT_ONLY);
    const { says, action, never = [] } = EXPECTED[role];
    for (const text of says) await expect(main(page)).toContainText(text);
    for (const text of [...never, 'Export Data', 'Create Position']) await expect(main(page)).not.toContainText(text);
    if (action) await expect(main(page).getByRole('link', { name: action, exact: true }).first()).toBeVisible();

    const links = await main(page).locator('a[href^="/"]').evaluateAll((all) => all.map((a) => a.getAttribute('href') ?? ''));
    expect(links.filter((href) => HR_ONLY.test(href))).toEqual([]);
    expect(problems).toEqual([]);
    await page.screenshot({ path: info.outputPath(`${role}.png`), fullPage: true });
  });
}

test('with the HR modules, a line manager sees requests from their own team only', async ({ page }, info) => {
  const problems = await open(page, 'LINE_MANAGER', FULL);
  await expect(main(page)).toContainText('1 leave request is waiting on you.');
  await expect(region(page, 'Overtime requests')).toContainText('Anele Zulu');
  await expect(main(page)).not.toContainText('Someone Else');
  expect(problems).toEqual([]);
  await page.screenshot({ path: info.outputPath('LINE_MANAGER-full.png'), fullPage: true });
});

test('with the HR modules, executives see headcount and HR sees new starters', async ({ page, browser }, info) => {
  const problems = await open(page, 'EXECUTIVE', FULL);
  await expect(region(page, 'Headcount')).toContainText('412 employees');
  expect(problems).toEqual([]);
  await page.screenshot({ path: info.outputPath('EXECUTIVE-full.png'), fullPage: true });

  const hr = await (await browser.newContext({ baseURL: new URL(page.url()).origin })).newPage();
  expect(await open(hr, 'HR_MANAGER', FULL)).toEqual([]);
  await expect(region(hr, 'New starters')).toContainText('1 without');
});

test('an interviewer goes straight to the feedback form', async ({ page }) => {
  await open(page, 'INTERVIEWER', RECRUITMENT_ONLY);
  await expect(region(page, 'Feedback you owe').getByRole('link', { name: 'Submit Feedback' })).toHaveAttribute('href', '/interviews?feedback=i2');
});

test('RECRUITER: opens on their own vacancies, and the filter can be removed', async ({ page }, info) => {
  const problems = await open(page, 'RECRUITER', RECRUITMENT_ONLY);
  const figures = (applications: number, unscreened: number) => ({ openAdverts: 1, advertsPastDeadline: 0, applications,
    applicationsLast7Days: 0, unscreened, interviewsAwaitingFeedback: 0, offersExpiringSoon: 0, offersLapsed: 0, offersSettled: 0, offersAccepted: 0, pipelineAvailable: false });
  const isMine = (route: Route) => new URL(route.request().url()).searchParams.get('mine') === 'true';
  await page.route('**/api/analytics/recruiter-overview**', (route) => route.fulfill({ json: isMine(route) ? figures(3, 2) : figures(40, 7) }));
  await page.route('**/api/applications/manage/search**', (route) => route.fulfill({ json: page1(isMine(route) ? APPLICATIONS.slice(4, 5) : APPLICATIONS) }));
  await page.reload();

  await expect(main(page)).toContainText('2 applications have not been screened.', { timeout: 30_000 });
  await expect(main(page)).toContainText('3 applications');
  await expect(main(page)).toContainText('Fund Accountant');
  await expect(main(page)).not.toContainText('Risk Analyst');
  await page.screenshot({ path: info.outputPath('mine.png') });

  await page.getByRole('button', { name: 'Remove filter: Your vacancies' }).click();
  await expect(main(page)).toContainText('7 applications have not been screened.');
  await expect(main(page)).toContainText('Risk Analyst');
  await page.screenshot({ path: info.outputPath('everyone.png') });

  await page.getByRole('button', { name: 'Show only your vacancies' }).click();
  await expect(main(page)).toContainText('2 applications have not been screened.');
  await expect(main(page)).not.toContainText('Risk Analyst');
  expect(problems).toEqual([]);
});

test('RECRUITER: sees each open job, and every count opens the list it counted', async ({ page }, info) => {
  const problems = await open(page, 'RECRUITER', RECRUITMENT_ONLY);
  const jobs = region(page, 'Your open jobs');
  await expect(jobs.getByRole('row', { name: /Compliance Officer/ })).toContainText('5 working days over');
  await expect(jobs.getByRole('link', { name: 'Compliance Officer' })).toHaveAttribute('href', '/requisitions/req-1');
  await expect(region(page, 'To screen')).toContainText('6 received in the last 7 days');
  await expect(region(page, 'Hired')).toContainText('4 this year');
  await expect(region(page, 'Hired')).toContainText('12 in total');
  await expect(main(page)).toContainText('Time to hire, counted from approval, on your requisitions.');
  await page.screenshot({ path: info.outputPath('jobs.png'), fullPage: true });
  expect(problems).toEqual([]);

  await page.getByRole('button', { name: 'Remove filter: Your vacancies' }).click();
  await expect(region(page, 'Open jobs')).toContainText('Compliance Officer');
  await expect(region(page, 'Hired').getByRole('link')).toHaveAttribute('href', '/applications?filter=hired&everyone=1');

  for (const [path, api, sent] of [
    ['/applications?filter=in-process', '/api/applications?', /SCREENING.*REFERENCE_CHECK/],
    ['/job-postings?filter=closing-soon', '/api/job-postings/search?', /closingSoon=true/],
  ] as const) {
    const request = page.waitForRequest((r) => r.url().includes(api) && sent.test(decodeURIComponent(r.url())));
    await page.goto(path);
    expect((await request).url()).toContain('mine=true');
  }
});
