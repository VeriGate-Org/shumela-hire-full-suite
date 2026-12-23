import { test, expect, Page, Route } from '@playwright/test';
import { rolePermissions } from '../src/config/permissions';

/**
 * The "Your vacancies" filter on Requisitions, Job Postings, Applications, Pipeline, Interviews and Offers: on for a Recruiter,
 * removable, and the same for the list and the counts above it. The API is stubbed at the network.
 */

const MINE = 'Mandla Mine';
const OTHER = 'Olga Other';
const person = (full: string) => ({ id: full, name: full.split(' ')[0], surname: full.split(' ')[1] });
const application = (full: string) => ({ id: `app-${full}`, applicantName: full, applicant: person(full), jobTitle: 'Analyst',
  department: 'Finance', status: 'SUBMITTED', pipelineStage: 'APPLICATION_RECEIVED', submittedAt: '2026-12-01T08:00:00', daysFromSubmission: 9 });
const interview = (full: string) => ({ id: `int-${full}`, title: 'Panel', type: 'PANEL', round: 'FINAL', status: 'COMPLETED', requiresFeedback: true,
  scheduledAt: '2026-12-01T08:00:00', durationMinutes: 60, application: { ...application(full), jobPosting: { title: 'Analyst' } } });
const offer = (full: string) => ({ id: `off-${full}`, offerNumber: 'OF-1', status: 'SENT', jobTitle: 'Analyst', baseSalary: 500000, currency: 'ZAR',
  offerExpiryDate: new Date(Date.now() + 3 * 86_400_000).toISOString(), application: application(full) });
const requisition = (full: string) => ({ id: `req-${full}`, jobTitle: `Analyst for ${full}`, department: 'Finance', status: 'DRAFT',
  createdAt: '2026-12-01T08:00:00', updatedAt: '2026-12-01T08:00:00' });
const posting = (full: string) => ({ id: `post-${full}`, title: `Analyst for ${full}`, department: 'Finance', status: 'PENDING_APPROVAL',
  statusDisplayName: 'Pending', statusCssClass: '', employmentTypeDisplayName: 'Permanent', salaryRange: 'R1', applicationsCount: 0, viewsCount: 0, createdAt: '2026-12-01T08:00:00' });

const page1 = (content: unknown[]) => ({ content, totalElements: content.length, totalPages: 1, number: 0 });

interface Stub { asked: string[]; hold: (path: string) => () => void }

async function setUp(page: Page, role: keyof typeof rolePermissions): Promise<Stub> {
  test.slow();
  page.setDefaultNavigationTimeout(90_000);
  await page.setViewportSize({ width: 1440, height: 1200 });
  await page.addInitScript(([r, permissions]) => {
    sessionStorage.setItem('jwt_token', 'e2e-token');
    sessionStorage.setItem('mock_user', JSON.stringify({ id: 'me-1', name: 'Naledi Khumalo', email: 'me@example.com', role: r, permissions, tenantId: 'default' }));
  }, [role, rolePermissions[role]] as const);
  const asked: string[] = [];
  const held = new Map<string, Promise<void>>();
  await page.route('**/api/**', async (route: Route) => {
    const url = new URL(route.request().url());
    const mine = url.searchParams.get('mine') === 'true';
    const people = mine ? [MINE] : [MINE, OTHER];
    const n = people.length;
    const bodies: Record<string, unknown> = {
      '/api/applications': page1(people.map(application)),
      '/api/applications/manage/search': page1(people.map(application)),
      '/api/applications/summary': { countsByStatus: { SUBMITTED: n }, total: n, live: n, unscreened: n, unscreenedByAdvert: [], departments: ['Finance'], sources: [] },
      '/api/interviews': page1(people.map(interview)),
      '/api/interviews/summary': { countsByStatus: { COMPLETED: n }, total: n, awaitingWriteUp: n, awaitingWriteUpIds: [], slotPassed: 0, nextSevenDays: 0, today: 0 },
      '/api/offers/search': page1(people.map(offer)),
      '/api/offers/summary': { countsByStatus: { SENT: n }, total: n, withCandidate: n, expiringSoon: n, expiringImminently: 0, lapsed: 0, withoutExpiry: 0, committedValueExcluded: 0 },
      '/api/requisitions': page1(people.map(requisition)),
      '/api/requisitions/summary': { countsByStatus: { DRAFT: n }, total: n, awaitingDecision: 0 },
      '/api/requisitions/kpi-summary': { countsByBucket: { ON_TRACK: n }, itemsByBucket: {}, totalConsidered: n, unbucketed: 0 },
      '/api/job-postings/search': page1(people.map(posting)),
      '/api/job-postings/summary': { countsByStatus: { PENDING_APPROVAL: n }, total: n, openToApplicants: 0, pastDeadline: 0, awaitingApproval: n, applicationsReceived: 0 },
      '/api/features/enabled': ['RECRUITMENT'],
    };
    const key = `${url.pathname}${mine ? '?mine' : ''}`;
    asked.push(key);
    await held.get(key);
    if (url.pathname in bodies) return route.fulfill({ json: bodies[url.pathname] }).catch(() => {});
    return route.fulfill({ status: 404, json: {} }).catch(() => {});
  });
  return { asked, hold: (path) => { let release = () => {}; held.set(path, new Promise((r) => { release = r; })); return release; } };
}

const main = (page: Page) => page.locator('main').first();
const remove = (page: Page) => page.getByRole('button', { name: 'Remove filter: Your vacancies' });
const restore = (page: Page) => page.getByRole('button', { name: 'Show only your vacancies' });

const PAGES = [
  { path: '/requisitions', list: '/api/requisitions', counts: '/api/requisitions/summary', one: '1 requisition on your vacancies', both: '2 requisitions across the organisation' },
  { path: '/job-postings', list: '/api/job-postings/search', counts: '/api/job-postings/summary', one: '1 advert ·', both: '2 adverts ·' },
  { path: '/applications', list: '/api/applications', counts: '/api/applications/summary', one: '1 live of 1 received', both: '2 live of 2 received' },
  { path: '/pipeline', list: '/api/applications/manage/search', counts: '/api/pipeline/analytics', one: '1 candidate ·', both: '2 candidates ·' },
  { path: '/interviews', list: '/api/interviews', counts: '/api/interviews/summary', one: '1 interview on record', both: '2 interviews on record' },
  { path: '/offers', list: '/api/offers/search', counts: '/api/offers/summary', one: '1 offers ·', both: '2 offers ·' },
];

for (const { path, list, counts, one, both } of PAGES) {
  test(`${path}: a Recruiter starts on their own vacancies and can remove the filter`, async ({ page }, info) => {
    const { asked } = await setUp(page, 'RECRUITER');
    await page.goto(path);
    await expect(remove(page)).toBeVisible({ timeout: 30_000 });
    await expect(main(page)).toContainText(one);
    await expect(main(page)).toContainText(/Mandla/);
    await expect(main(page)).not.toContainText(/Olga/);
    // Everyone's records are never fetched on the way in.
    expect(asked).toEqual(expect.arrayContaining([`${list}?mine`, `${counts}?mine`]));
    expect(asked).not.toContain(list);
    expect(asked).not.toContain(counts);
    await page.screenshot({ path: info.outputPath(`${path.slice(1)}.png`) });

    await remove(page).click();
    await expect(main(page)).toContainText(both);
    await expect(main(page)).toContainText(/Olga/);
    await restore(page).click();
    await expect(main(page)).toContainText(one);
    await expect(main(page)).not.toContainText(/Olga/);
  });

  test(`${path}: opens unfiltered from an unfiltered dashboard, and other roles have no filter`, async ({ page }) => {
    await setUp(page, 'RECRUITER');
    await page.goto(`${path}?everyone=1`);
    await expect(restore(page)).toBeVisible({ timeout: 30_000 });
    await expect(main(page)).toContainText(/Olga/);

    const other = await page.context().newPage();
    const { asked } = await setUp(other, 'HR_MANAGER');
    await other.goto(path);
    await expect(main(other)).toContainText(/Olga/, { timeout: 30_000 });
    await expect(remove(other)).toHaveCount(0);
    await expect(restore(other)).toHaveCount(0);
    expect(asked.filter((key) => key.endsWith('?mine'))).toEqual([]);
  });
}

test('/requisitions: the time-to-hire figures follow the filter', async ({ page }) => {
  const { asked } = await setUp(page, 'RECRUITER');
  await page.goto('/requisitions');
  await expect.poll(() => asked, { timeout: 30_000 }).toContain('/api/requisitions/kpi-summary?mine');
  expect(asked).not.toContain('/api/requisitions/kpi-summary');
  await remove(page).click();
  await expect.poll(() => asked).toContain('/api/requisitions/kpi-summary');
});

test('a slow answer to a filter since removed does not replace the newer one', async ({ page }) => {
  const { hold } = await setUp(page, 'RECRUITER');
  await page.goto('/applications?everyone=1');
  await expect(main(page)).toContainText(/Olga/, { timeout: 30_000 });
  const release = hold('/api/applications?mine');
  await restore(page).click();
  await remove(page).click();
  await expect(main(page)).toContainText(/Olga/);
  release();
  await page.waitForTimeout(500);
  await expect(main(page)).toContainText(/Olga/);
});
