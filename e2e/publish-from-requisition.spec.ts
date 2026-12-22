import { test, expect, Page, Route } from '@playwright/test';

/**
 * Raising a job posting from an approved requisition, in a real browser.
 *
 * The job details come from the requisition and cannot be edited; only the channels can. The
 * channels are pre-ticked from Settings, and the last button submits for approval. What matters is the
 * request the browser sends, so that is what these tests assert.
 *
 * The API is stubbed at the network boundary; routing, hydration, the auth context and the
 * component are the real application.
 */

const REQ_ID = 'req-0000-4000-8000-000000000001';

const REQUISITION = {
  id: REQ_ID,
  jobTitle: 'Senior Investment Analyst',
  department: 'Finance',
  location: 'Sandton',
  status: 'APPROVED',
};

const PREVIEW = {
  posting: {
    title: 'Senior Investment Analyst',
    department: 'Finance',
    location: 'Sandton',
    employmentType: 'FULL_TIME',
    experienceLevel: 'SENIOR',
    positionsAvailable: 1,
    description: '<p>Analyse investment proposals for the development finance book.</p>',
    salaryMin: 700000,
    salaryMax: 900000,
    salaryCurrency: 'ZAR',
  },
  existingPostings: [],
};

const BOARDS = [
  { type: 'INTERNAL_PORTAL', displayName: 'Internal Portal', requiresApiIntegration: false, status: 'disconnected', isDefaultApproved: true },
  { type: 'PUBLIC_WEBSITE', displayName: 'Public Website', requiresApiIntegration: false, status: 'disconnected', isDefaultApproved: true },
  { type: 'LINKEDIN', displayName: 'LinkedIn', requiresApiIntegration: true, status: 'disconnected', isDefaultApproved: false },
  { type: 'PNET', displayName: 'PNet', requiresApiIntegration: true, status: 'disconnected', isDefaultApproved: false },
];

async function signInAs(page: Page, role: string) {
  await page.addInitScript(
    ([r]) => {
      sessionStorage.setItem('jwt_token', 'e2e-token');
      sessionStorage.setItem('mock_user', JSON.stringify({
        id: 'e2e-user',
        name: 'E2E User',
        email: 'e2e@example.com',
        role: r,
        permissions: ['view_dashboard', 'manage_jobs', 'manage_requisitions'],
        tenantId: 'default',
      }));
    },
    [role] as const,
  );
}

async function stubApi(page: Page) {
  const published: unknown[] = [];
  const json = (route: Route, body: unknown, status = 200) =>
    route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(body) });

  await page.route('**/api/**', async (route) => {
    const url = new URL(route.request().url());
    const path = url.pathname;
    const method = route.request().method();

    if (path === '/api/requisitions') return json(route, { content: [REQUISITION] });
    if (path === `/api/job-postings/from-requisition/${REQ_ID}/preview`) return json(route, PREVIEW);
    if (path === '/api/job-postings/from-requisition' && method === 'POST') {
      published.push(JSON.parse(route.request().postData() ?? '{}'));
      return json(route, { posting: { id: 'posting-1' }, channels: [], boardResults: [] }, 201);
    }
    if (path === '/api/job-boards/available-boards') return json(route, BOARDS);
    if (path.startsWith('/api/job-boards')) return json(route, []);
    return json(route, {});
  });
  return published;
}

test.beforeEach(async ({ page }) => {
  test.slow();
  page.setDefaultNavigationTimeout(90_000);
  await page.setViewportSize({ width: 1440, height: 1000 });
  await signInAs(page, 'RECRUITER');
});

test('a recruiter picks an approved requisition, reviews it read-only, and submits it for approval with the chosen channels', async ({ page }) => {
  const published = await stubApi(page);
  await page.goto('/job-postings/new');

  const next = page.getByRole('button', { name: /^next/i });
  await expect(next).toBeDisabled();
  await page.getByRole('radio', { name: /senior investment analyst/i }).check();
  await expect(next).toBeEnabled();
  await next.click();

  // Details are read-only: shown, but nothing to type into.
  const details = page.getByTestId('requisition-details');
  await expect(details).toContainText('Finance');
  await expect(details).toContainText('Sandton');
  await expect(details.getByRole('textbox')).toHaveCount(0);
  await next.click();

  // Settings' defaults are pre-ticked; the rest are offered.
  await expect(page.getByRole('checkbox', { name: 'Internal Portal' })).toBeChecked();
  await expect(page.getByRole('checkbox', { name: 'Public Website' })).toBeChecked();
  await expect(page.getByRole('checkbox', { name: 'LinkedIn' })).not.toBeChecked();
  await page.getByRole('checkbox', { name: 'Public Website' }).uncheck();
  await page.getByRole('checkbox', { name: 'LinkedIn' }).check();
  await next.click();

  await expect(page.getByText(/other than you must approve it first/i)).toBeVisible();

  // The review repeats every detail, and only the channels that were chosen.
  const review = page.getByTestId('posting-review');
  const reviewed = review.getByRole('region', { name: 'Details' });
  for (const text of [
    'Senior Investment Analyst', 'Finance', 'Sandton', 'Positions available', 'No deadline',
    'Analyse investment proposals for the development finance book.', 'Requirements', 'Benefits',
  ]) await expect(reviewed).toContainText(text);
  await expect(reviewed).toContainText(/ZAR 700\s000 – ZAR 900\s000/);
  const channels = review.getByRole('region', { name: /^Channels/ });
  await expect(channels.getByRole('listitem')).toHaveText([/Internal Portal/, /LinkedIn/]);
  await page.screenshot({ path: test.info().outputPath('review.png'), fullPage: true });

  // Changing the channels goes back to that step with the choice kept.
  await channels.getByRole('button', { name: 'Change channels' }).click();
  await expect(page.getByRole('checkbox', { name: 'LinkedIn' })).toBeChecked();
  await next.click();
  await expect(page.getByRole('button', { name: 'Publish', exact: true })).toHaveCount(0);
  await page.getByRole('button', { name: 'Submit for approval', exact: true }).click();

  await expect.poll(() => published.length).toBe(1);
  expect(published[0]).toEqual({ requisitionId: REQ_ID, boardTypes: ['INTERNAL_PORTAL', 'LINKEDIN'] });
  // The detail route compiles on first request in the dev server; give the navigation time.
  await expect(page).toHaveURL(/\/job-postings\/posting-1$/, { timeout: 60_000 });
});

test('arriving from a requisition pre-selects it', async ({ page }) => {
  await stubApi(page);
  await page.goto(`/job-postings/new?requisitionId=${REQ_ID}`);

  // The first load of a run can be slow in the dev server.
  await expect(page.getByRole('radio', { name: /senior investment analyst/i })).toBeChecked({ timeout: 30_000 });
  await expect(page.getByRole('button', { name: /^next/i })).toBeEnabled();
});

test('submitting needs at least one channel', async ({ page }) => {
  await stubApi(page);
  await page.goto(`/job-postings/new?requisitionId=${REQ_ID}`);
  const next = page.getByRole('button', { name: /^next/i });
  await next.click();
  await next.click();

  await page.getByRole('checkbox', { name: 'Internal Portal' }).uncheck();
  await page.getByRole('checkbox', { name: 'Public Website' }).uncheck();
  await expect(next).toBeDisabled();
});
