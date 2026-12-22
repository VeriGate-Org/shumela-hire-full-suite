import { test, expect, Page, Route } from '@playwright/test';

/** Leaving the requisition form with Cancel. The API is stubbed at the network boundary. */

const ID = 'req-0000-4000-8000-000000000001';
const REQUISITION = {
  id: ID,
  status: 'DRAFT',
  jobTitle: 'Talent Acquisition Manager',
  department: 'Human Capital Business Partners',
  location: 'Cape Town',
  employmentType: 'FULL_TIME',
  salaryMin: 460000,
  salaryMax: 560000,
  description: '<p>Leads recruitment.</p><ul><li>Plans hiring</li></ul>',
  createdAt: '2026-11-02T08:00:00',
  updatedAt: '2026-11-02T08:00:00',
  approvalHistory: [],
};

let writes: string[];

test.beforeEach(async ({ page }) => {
  test.slow();
  page.setDefaultNavigationTimeout(90_000);
  await page.setViewportSize({ width: 1440, height: 1100 });
  await page.addInitScript(() => {
    sessionStorage.setItem('jwt_token', 'e2e-token');
    sessionStorage.setItem('mock_user', JSON.stringify({
      id: 'me-1', name: 'Sipho Dlamini', email: 'me@example.com', role: 'RECRUITER',
      permissions: ['view_dashboard', 'view_requisitions', 'manage_requisitions'], tenantId: 'default',
    }));
  });
  writes = [];
  const json = (route: Route, body: unknown) =>
    route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(body) });
  await page.route('**/api/**', (route) => {
    const path = new URL(route.request().url()).pathname;
    if (path.startsWith('/api/requisitions') && route.request().method() !== 'GET') writes.push(path);
    if (path === `/api/requisitions/${ID}`) return json(route, REQUISITION);
    if (path === '/api/lookups' || path === '/api/requisitions/kpi-summary') return route.fulfill({ status: 503, body: '' });
    if (path === '/api/departments/names') return json(route, ['Human Capital Business Partners']);
    if (/team|interviewers|departments|background-checks|assigned-recruiters|audit/.test(path)) return json(route, []);
    return json(route, {});
  });
});

const cancel = (page: Page) => page.getByRole('button', { name: 'Cancel', exact: true });
const open = async (page: Page, url: string) => {
  await page.goto(url);
  await expect(cancel(page)).toBeVisible({ timeout: 30_000 });
};
const next = (page: Page) => page.getByRole('button', { name: /^next/i });
const title = (page: Page) => page.getByLabel('Job Title *');
const drafts = (page: Page) =>
  page.evaluate(() => Object.keys(localStorage).filter((k) => k.startsWith('wizard-draft:')).length);

test('nothing changed: Cancel is on every step and goes straight back to the requisition', async ({ page }) => {
  await open(page, `/requisitions/new?edit=${ID}`);
  await page.screenshot({ path: test.info().outputPath('first-step.png') });
  for (let step = 0; step < 4; step += 1) {
    await next(page).click();
    await expect(cancel(page)).toBeVisible();
  }
  await page.screenshot({ path: test.info().outputPath('review.png'), fullPage: true });
  await cancel(page).click();
  await expect(page).toHaveURL(new RegExp(`/requisitions/${ID}`));
  expect(writes).toEqual([]);
});

test('changed: it asks first, and discarding saves nothing', async ({ page }) => {
  await open(page, `/requisitions/new?edit=${ID}`);
  await title(page).fill('Something else');
  await cancel(page).click();
  const dialog = page.getByRole('dialog');
  await expect(dialog).toContainText('Discard your changes?');
  await page.screenshot({ path: test.info().outputPath('confirm.png') });
  await dialog.getByRole('button', { name: 'Keep editing' }).click();
  await expect(title(page)).toHaveValue('Something else');

  await cancel(page).click();
  await dialog.getByRole('button', { name: 'Discard', exact: true }).click();
  await expect(page).toHaveURL(new RegExp(`/requisitions/${ID}`));
  expect(writes).toEqual([]);
});

test('a change made only in the description counts', async ({ page }) => {
  await open(page, `/requisitions/new?edit=${ID}`);
  await next(page).click();
  await next(page).click();
  await page.locator('[contenteditable=true]').click();
  await page.keyboard.type('More. ');
  await cancel(page).click();
  await expect(page.getByRole('dialog')).toContainText('Discard your changes?');
});

test('new: discarding also removes the autosaved draft', async ({ page }) => {
  await open(page, '/requisitions/new');
  await title(page).fill('Actuary');
  await expect.poll(() => drafts(page), { timeout: 10_000 }).toBe(1);
  await cancel(page).click();
  await page.getByRole('dialog').getByRole('button', { name: 'Discard', exact: true }).click();
  await expect(page).toHaveURL(/\/requisitions\/?$/);
  await page.waitForTimeout(2500); // longer than the autosave delay
  expect(await drafts(page)).toBe(0);
  await open(page, '/requisitions/new');
  await expect(title(page)).toHaveValue('');
});
